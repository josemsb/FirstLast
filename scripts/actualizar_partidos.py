"""
Actualización diaria de FirstLast, sin IA.

Lee de ESPN (JSON público) la tabla de cada liga y los partidos de hoy y
mañana, aplica la regla "primeros contra últimos" (25 % de la tabla, igual
que la app) y deja en Firestore ("game") exactamente esos partidos.

Lo que el script no puede resolver solo (una liga en fase final o por zonas,
un equipo que no está vinculado, ESPN que no responde) queda en la lista de
excepciones del reporte, para que Claude lo atienda. Para una liga sin tabla
utilizable, Claude puede dejar la tabla en scripts/tablas_manuales/<liga>.json:

  {"fecha": "2026-12-13", "fuente": "https://...", "tabla": ["team_id_1.º", "team_id_2.º", ...]}

Uso:
  python scripts/actualizar_partidos.py            # actualiza Firestore
  python scripts/actualizar_partidos.py --prueba   # solo muestra, no escribe
  python scripts/actualizar_partidos.py --dias 2   # hoy y 2 días más (por defecto 1)
  python scripts/actualizar_partidos.py --liga liga_peruana   # solo esa liga
  python scripts/actualizar_partidos.py --equipos liga_argentina  # lista "id: nombre" de una liga
Salida: texto legible y scripts/ultimo_reporte.json.
"""

import argparse
import json
import math
import sys
import urllib.error
import urllib.request
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from zoneinfo import ZoneInfo

import firebase_admin
from firebase_admin import credentials, firestore
from google.cloud.firestore_v1.base_query import FieldFilter

BASE = Path(__file__).parent
SA_PATH = BASE / "serviceAccount.json"
MANUAL_DIR = BASE / "tablas_manuales"
REPORT_PATH = BASE / "ultimo_reporte.json"
TZ = ZoneInfo("America/Lima")
ESPN = "https://site.api.espn.com/apis"

# Primeros/últimos = 25 % de la tabla, redondeado hacia arriba (model/TopBottomRule.kt)
TOP_BOTTOM_SHARE = 0.25


def top_bottom_count(size: int, override=None) -> int:
    if isinstance(override, int) and override > 0:
        return override
    return math.ceil(size * TOP_BOTTOM_SHARE)


def is_top_vs_bottom(home_pos: int, away_pos: int, size: int, k: int) -> bool:
    if k < 1 or 2 * k > size:
        return False
    top, bottom = range(1, k + 1), range(size - k + 1, size + 1)
    return (home_pos in top and away_pos in bottom) or (away_pos in top and home_pos in bottom)


def get_json(url: str):
    req = urllib.request.Request(url, headers={"User-Agent": "FirstLast/1.0"})
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.load(r)


# ── Tabla ────────────────────────────────────────────────────────────────────

class Skip(Exception):
    """La liga no se puede procesar sin ayuda; el mensaje va a las excepciones."""


def espn_standings(code: str, team_by_espn: dict) -> list[str]:
    """Lista de team_id en orden de posición."""
    data = get_json(f"{ESPN}/v2/sports/soccer/{code}/standings")
    groups = data.get("children") or []
    if len(groups) != 1:
        names = ", ".join(g.get("name", "?") for g in groups)
        raise Skip(f"ESPN muestra {len(groups)} grupos ({names}): fase final o tabla por zonas")
    rows = []
    unknown = []
    for e in groups[0]["standings"]["entries"]:
        rank = next((s.get("value") for s in e["stats"] if s["name"] == "rank"), None)
        espn_id = e["team"]["id"]
        if espn_id not in team_by_espn:
            unknown.append(f"{e['team']['displayName']} (espnId {espn_id})")
            continue
        rows.append((int(rank) if rank is not None else 0, team_by_espn[espn_id]))
    if unknown:
        raise Skip(f"equipos de la tabla sin vincular en Firestore: {unknown}")
    rows.sort()
    if [r for r, _ in rows] != list(range(1, len(rows) + 1)):
        raise Skip("posiciones de la tabla repetidas o con huecos")
    return [tid for _, tid in rows]


def manual_standings(league_id: str, today: date, known: set) -> list[str] | None:
    path = MANUAL_DIR / f"{league_id}.json"
    if not path.exists():
        return None
    data = json.loads(path.read_text(encoding="utf-8"))
    fecha = date.fromisoformat(data.get("fecha", "1900-01-01"))
    if (today - fecha).days > 1:
        raise Skip(f"la tabla manual es del {fecha}, está vencida")
    tabla = data.get("tabla") or []
    bad = [t for t in tabla if t not in known]
    if bad or len(set(tabla)) != len(tabla):
        raise Skip(f"tabla manual con IDs desconocidos o repetidos: {bad}")
    return tabla


# ── Partidos ─────────────────────────────────────────────────────────────────

def espn_fixtures(code: str, start_utc: datetime, end_utc: datetime) -> list[dict]:
    """Partidos que empiezan en [start_utc, end_utc). ESPN agrupa por fecha de EE. UU.,
    así que se piden también el día anterior y el siguiente y se filtra por hora."""
    out, seen = [], set()
    day = (start_utc - timedelta(days=1)).date()
    while day <= (end_utc + timedelta(days=1)).date():
        data = get_json(f"{ESPN}/site/v2/sports/soccer/{code}/scoreboard?dates={day:%Y%m%d}")
        for ev in data.get("events", []):
            if ev["id"] in seen:
                continue
            seen.add(ev["id"])
            kickoff = datetime.fromisoformat(ev["date"].replace("Z", "+00:00"))
            if not (start_utc <= kickoff < end_utc):
                continue
            comp = ev["competitions"][0]
            side = {c["homeAway"]: c["team"] for c in comp["competitors"]}
            out.append({
                "kickoff": kickoff,
                "home": side["home"], "away": side["away"],
                "state": ev["status"]["type"].get("state"),           # pre / in / post
                "postponed": ev["status"]["type"].get("name") in ("STATUS_POSTPONED", "STATUS_CANCELED"),
            })
        day += timedelta(days=1)
    return out


# ── Firestore ────────────────────────────────────────────────────────────────

def doc_id(league_id: str, home: str, away: str, kickoff: datetime) -> str:
    return f"{kickoff.astimezone(TZ):%Y-%m-%d}_{league_id}_{home}_{away}"


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("--prueba", action="store_true", help="no escribe en Firestore")
    ap.add_argument("--dias", type=int, default=1, help="días extra además de hoy")
    ap.add_argument("--liga", action="append", help="procesar solo esta liga (repetible)")
    ap.add_argument("--equipos", metavar="LIGA", help="lista los IDs de equipo de una liga y sale")
    args = ap.parse_args()

    now_local = datetime.now(TZ)
    today = now_local.date()
    start_local = now_local.replace(hour=0, minute=0, second=0, microsecond=0)
    start_utc = start_local.astimezone(timezone.utc)
    end_utc = (start_local + timedelta(days=args.dias + 1)).astimezone(timezone.utc)

    firebase_admin.initialize_app(credentials.Certificate(str(SA_PATH)))
    db = firestore.client()

    if args.equipos:
        for d in sorted(db.collection("team").where(filter=FieldFilter("tournament", "==", args.equipos)).stream(),
                        key=lambda d: d.id):
            print(f"{d.id}: {(d.to_dict() or {}).get('name', '')}")
        return

    tournaments = {d.id: d.to_dict() for d in db.collection("tournament").stream()}
    if args.liga:
        tournaments = {k: v for k, v in tournaments.items() if k in args.liga}
    teams = {d.id: d.to_dict() for d in db.collection("team").stream()}
    in_window = list(db.collection("game")
                     .where(filter=FieldFilter("date", ">=", start_utc))
                     .where(filter=FieldFilter("date", "<", end_utc)).stream())

    print(f"📅 {today:%d/%m/%Y}: partidos de hoy y {args.dias} día(s) más"
          f"{' — PRUEBA, no se escribe nada' if args.prueba else ''}\n")

    report = {"fecha": today.isoformat(), "prueba": args.prueba, "ligas": {}, "excepciones": []}
    total = 0
    for league_id, league in sorted(tournaments.items()):
        code = league.get("espnLeague")
        name = league.get("name", league_id)
        print(f"⚽ {name}")
        entry = report["ligas"].setdefault(league_id, {"partidos": []})
        known = {tid for tid, t in teams.items() if t.get("tournament") == league_id}
        team_by_espn = {t["espnId"]: tid for tid, t in teams.items()
                        if t.get("tournament") == league_id and t.get("espnId")}
        try:
            if not code:
                raise Skip("la liga no tiene espnLeague (corre scripts/vincular_espn.py)")
            try:
                fixtures = espn_fixtures(code, start_utc, end_utc)
            except (urllib.error.URLError, TimeoutError, ValueError, KeyError) as e:
                raise Skip(f"ESPN no respondió los partidos: {e}")
            playable = [f for f in fixtures if not f["postponed"]]
            if not playable:
                print("   — sin partidos en estos días")
                entry["estado"] = "sin partidos"
                standings = None
            else:
                standings = manual_standings(league_id, today, known)
                fuente = "tabla manual"
                if standings is None:
                    try:
                        standings = espn_standings(code, team_by_espn)
                    except (urllib.error.URLError, TimeoutError, ValueError, KeyError) as e:
                        raise Skip(f"ESPN no respondió la tabla: {e}")
                    fuente = "ESPN"
                n = len(standings)
                if league.get("size") and n != league["size"]:
                    raise Skip(f"la tabla tiene {n} equipos y la liga {league['size']}")
                k = top_bottom_count(n, league.get("topBottomCount"))
                pos = {tid: i + 1 for i, tid in enumerate(standings)}
                entry.update(estado="ok", fuente=fuente, equipos=n, primeros_ultimos=k)

            games = []
            for f in playable if standings else []:
                h, a = team_by_espn.get(f["home"]["id"]), team_by_espn.get(f["away"]["id"])
                if not h or not a:
                    raise Skip(f"partido con equipo sin vincular: "
                               f"{f['home']['displayName']} vs {f['away']['displayName']}")
                if h not in pos or a not in pos:
                    raise Skip(f"{teams[h]['name'] if h not in pos else teams[a]['name']} juega "
                               f"pero no está en la tabla ({fuente})")
                if not is_top_vs_bottom(pos[h], pos[a], n, k):
                    continue
                games.append((h, a, f["kickoff"]))
                local = f["kickoff"].astimezone(TZ)
                print(f"   ✅ {teams[h]['name']} ({pos[h]}.º) vs {teams[a]['name']} ({pos[a]}.º) — {local:%d/%m %H:%M}")
                entry["partidos"].append(f"{teams[h]['name']} ({pos[h]}) vs {teams[a]['name']} ({pos[a]}) {local:%d/%m %H:%M}")
            if standings and not games:
                print(f"   — {len(playable)} partido(s), ninguno de primeros contra últimos")

            # Firestore queda con exactamente estos partidos de la liga en la ventana
            keep = set()
            for h, a, ko in games:
                did = doc_id(league_id, h, a, ko)
                keep.add(did)
                if not args.prueba:
                    db.collection("game").document(did).set({
                        "season": league_id, "homeTeam": h, "visitingTeam": a,
                        "homePosition": pos[h], "visitingPosition": pos[a],
                        "leagueSize": n, "topBottomCount": k, "date": ko,
                    })
            for d in in_window:
                if (d.to_dict() or {}).get("season") == league_id and d.id not in keep:
                    print(f"   🗑️  ya no cumple la regla, se quita: {d.id}")
                    if not args.prueba:
                        d.reference.delete()
            total += len(games)
        except Exception as e:   # Skip u otro error: la liga queda para revisión, las demás siguen
            if not isinstance(e, Skip):
                e = f"error inesperado: {type(e).__name__}: {e}"
            print(f"   ⚠️  {e}")
            entry["estado"] = "excepción"
            report["excepciones"].append({"liga": league_id, "nombre": name, "motivo": str(e)})

    print(f"\n✅ {total} partido(s) primeros contra últimos guardados.")
    if report["excepciones"]:
        print(f"⚠️  {len(report['excepciones'])} liga(s) necesitan revisión: "
              f"{[x['liga'] for x in report['excepciones']]}")
    REPORT_PATH.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
