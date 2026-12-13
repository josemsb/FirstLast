"""
Une los equipos y ligas de Firestore con sus IDs de ESPN (se corre una vez por
temporada, o cuando sube un equipo nuevo).

  tournament/<id>.espnLeague  ←  código de liga de ESPN (ej. "per.1")
  team/<id>.espnId            ←  ID del equipo en ESPN (ej. "2680")

Uso:
  python scripts/vincular_espn.py            # solo muestra qué haría
  python scripts/vincular_espn.py --aplicar  # escribe en Firestore
  ... --aplicar --crear-faltantes            # además crea los equipos de ESPN que no
                                             # están en Firestore (ascendidos), sin logo
"""

import argparse
import json
import re
import sys
import unicodedata
import urllib.request
from pathlib import Path

import firebase_admin
from firebase_admin import credentials, firestore

SA_PATH = Path(__file__).parent / "serviceAccount.json"

# Liga de Firestore → código de ESPN
ESPN_LEAGUES = {
    "premier_league":   "eng.1",
    "liga_espanola":    "esp.1",
    "bundesliga":       "ger.1",
    "serie_a":          "ita.1",
    "ligue_1":          "fra.1",
    "liga_brasilera":   "bra.1",
    "liga_argentina":   "arg.1",
    "liga_mexicana":    "mex.1",
    "liga_colombiana":  "col.1",
    "liga_chilena":     "chi.1",
    "liga_peruana":     "per.1",
    "liga_ecuatoriana": "ecu.1",
    "liga_uruguaya":    "uru.1",
}

# Uniones que la comparación de nombres no resuelve sola: team_id → espnId
MANUAL: dict[str, str] = {
    "atletico_mineiro": "7632",    # Atlético-MG
    "rcd_espanol":      "88",      # Espanyol
    "gimnasia_esgrima": "9",       # Gimnasia La Plata
    "independiente":    "9744",    # Independiente Rivadavia (no el de Avellaneda)
}

WORDS_TO_DROP = {"fc", "cf", "club", "de", "sc", "ac", "cd", "ca", "afc", "the", "y", "and", "sad", "ssc", "as"}


def norm(text: str) -> str:
    t = unicodedata.normalize("NFKD", text.lower()).encode("ascii", "ignore").decode()
    words = [w for w in re.split(r"[^a-z0-9]+", t) if w and w not in WORDS_TO_DROP]
    return " ".join(words)


def espn_teams(code: str) -> list[dict]:
    url = f"https://site.api.espn.com/apis/site/v2/sports/soccer/{code}/teams"
    with urllib.request.urlopen(url, timeout=20) as r:
        data = json.load(r)
    return [t["team"] for t in data["sports"][0]["leagues"][0]["teams"]]


def candidates(team: dict) -> set[str]:
    keys = {team.get(k) for k in ("displayName", "shortDisplayName", "name", "location", "nickname")}
    return {norm(k) for k in keys if k}


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("--aplicar", action="store_true")
    ap.add_argument("--crear-faltantes", action="store_true")
    args = ap.parse_args()

    firebase_admin.initialize_app(credentials.Certificate(str(SA_PATH)))
    db = firestore.client()

    all_ids = set()
    countries = {d.id: (d.to_dict() or {}).get("country", "") for d in db.collection("tournament").stream()}
    teams_by_league: dict[str, dict] = {}
    for d in db.collection("team").stream():
        t = d.to_dict() or {}
        teams_by_league.setdefault(t.get("tournament"), {})[d.id] = t
        all_ids.add(d.id)

    updates = []
    for league_id, code in ESPN_LEAGUES.items():
        ours = teams_by_league.get(league_id, {})
        theirs = espn_teams(code)
        by_key: dict[str, list] = {}
        for t in theirs:
            for k in candidates(t):
                by_key.setdefault(k, []).append(t)

        used, linked, missing = set(), {}, []
        for tid, t in sorted(ours.items()):
            if tid in MANUAL:
                linked[tid] = MANUAL[tid]
                continue
            keys = {norm(t.get("name", "")), norm(tid.replace("_", " "))}
            hits = {e["id"]: e for k in keys for e in by_key.get(k, [])}
            if len(hits) != 1:
                # nombre contenido en otro (ej. "Alianza Lima" ⊂ "Club Alianza Lima")
                hits = {e["id"]: e for e in theirs
                        if any(k and (k in c or c in k) for k in keys for c in candidates(e))}
            if len(hits) == 1:
                linked[tid] = next(iter(hits))
            else:
                missing.append(f"{tid} ({t.get('name')}){' — varios: ' + ', '.join(e['displayName'] for e in hits.values()) if hits else ''}")
        used = set(linked.values())
        dupes = {v for v in used if list(linked.values()).count(v) > 1}
        free_teams = [t for t in theirs if t["id"] not in used]
        free = [f"{t['id']}: {t['displayName']}" for t in free_teams]

        print(f"\n⚽ {league_id} ({code}): {len(linked)}/{len(ours)} unidos, ESPN tiene {len(theirs)}")
        for tid, eid in sorted(linked.items()):
            name = next(t["displayName"] for t in theirs if t["id"] == eid) if eid in {t["id"] for t in theirs} else "?"
            flag = "  ⚠️ repetido" if eid in dupes else ""
            print(f"  {tid:28} → {eid:6} {name}{flag}")
        if missing:
            print(f"  ❓ Sin unir en Firestore: {missing}")
        if free:
            print(f"  · Equipos de ESPN sin pareja: {free}")

        updates.append(("tournament", league_id, {"espnLeague": code}))
        updates += [("team", tid, {"espnId": eid}) for tid, eid in linked.items() if eid not in dupes]
        if args.crear_faltantes:
            for t in free_teams:
                new_id = norm(t["displayName"]).replace(" ", "_")
                if new_id in all_ids:
                    new_id = f"{new_id}_{code.split('.')[0]}"
                all_ids.add(new_id)
                print(f"  + crear team/{new_id}: {t['displayName']}")
                updates.append(("new", new_id, {
                    "name": t["displayName"], "tournament": league_id,
                    "country": countries.get(league_id, ""), "city": t.get("location", ""),
                    "stadium": "", "espnId": t["id"],
                }))

    if not args.aplicar:
        print(f"\n(prueba) Se escribirían {len(updates)} campos. Usa --aplicar para guardarlos.")
        return
    batch, n = db.batch(), 0
    for coll, did, data in updates:
        if coll == "new":
            batch.set(db.collection("team").document(did), data)
        else:
            batch.update(db.collection(coll).document(did), data)
        n += 1
        if n % 400 == 0:
            batch.commit()
            batch = db.batch()
    batch.commit()
    print(f"\n✅ Escritos {n} campos")


if __name__ == "__main__":
    main()
