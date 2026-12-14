"""
Actualización diaria de FirstLast, sin IA. Se guía por las fechas (jornadas).

Para cada liga lee de ESPN (JSON público) el calendario y los partidos de los
próximos días, y los agrupa en fechas: partidos seguidos sin días libres entre
medio y sin que un equipo juegue dos veces. Cuando la próxima fecha empieza en
3 días o menos y todavía no se publicó:

  1. toma la tabla (la del cierre de la fecha anterior: entre fechas no se juega),
  2. aplica la regla "primeros contra últimos" (25 %, igual que la app) a todos
     los partidos de esa fecha,
  3. los guarda en Firestore ("game") con esas posiciones, que ya no cambian, más
     la foto de la tabla de cada equipo (puntos, G-E-P, goles, zona) y el estadio,
     para la ficha del duelo, y
  4. anota la fecha como publicada en tournament.<liga>.fechaPublicada.

Los demás días no pide la tabla: solo revisa si un partido ya publicado cambió
de hora o se postergó, y guarda el marcador final de los que ya se jugaron
(homeScore, visitingScore, status = "final") para la sección de resultados.

Lo que no puede resolver solo (liga en fase final o por zonas, equipo sin
vincular, ESPN caído) queda como excepción en el reporte, para que Claude lo
atienda, y esa fecha no se marca como publicada. Para una liga sin tabla
utilizable, Claude puede dejar la tabla en scripts/tablas_manuales/<liga>.json:

  {"fecha": "2026-12-13", "fuente": "https://...", "tabla": ["team_id_1.º", "team_id_2.º", ...]}

Uso:
  python scripts/actualizar_partidos.py                  # actualiza Firestore
  python scripts/actualizar_partidos.py --prueba         # solo muestra, no escribe
  python scripts/actualizar_partidos.py --liga liga_peruana        # solo esa liga
  python scripts/actualizar_partidos.py --equipos liga_argentina   # lista "id: nombre"
  python scripts/actualizar_partidos.py --anticipacion 2 # publicar 2 días antes (por defecto 3)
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
LOOK_BACK_DAYS = 5      # para reconocer la fecha en curso
LOOK_AHEAD_DAYS = 10    # para ver la próxima fecha completa
MATCH_DURATION = timedelta(hours=2, minutes=30)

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


class Skip(Exception):
    """La liga no se puede procesar sin ayuda; el mensaje va a las excepciones."""


# ── Partidos y fechas ────────────────────────────────────────────────────────

def parse_event(ev: dict) -> dict:
    comp = ev["competitions"][0]
    side = {c["homeAway"]: c["team"] for c in comp["competitors"]}
    score = {c["homeAway"]: c.get("score") for c in comp["competitors"]}
    status_type = ev["status"]["type"]
    status = status_type.get("name", "")
    postponed = status in ("STATUS_POSTPONED", "STATUS_CANCELED", "STATUS_SUSPENDED", "STATUS_ABANDONED")
    finished = bool(status_type.get("completed")) and not postponed
    return {
        "id": ev["id"],
        "kickoff": datetime.fromisoformat(ev["date"].replace("Z", "+00:00")),
        "home": side["home"], "away": side["away"],
        "postponed": postponed,
        "venue": (comp.get("venue") or {}).get("fullName"),
        # Marcador final, solo si el partido terminó y ESPN trae los dos goles
        "result": (to_int(score.get("home")), to_int(score.get("away"))) if finished else None,
    }


def to_int(v):
    try:
        return int(v)
    except (TypeError, ValueError):
        return None


def espn_events(code: str, today: date) -> list[dict]:
    """Partidos de la liga desde unos días atrás hasta unos días adelante, en orden."""
    first = get_json(f"{ESPN}/site/v2/sports/soccer/{code}/scoreboard?dates={today:%Y%m%d}")
    calendar = (first.get("leagues") or [{}])[0].get("calendar") or []
    days = sorted({date.fromisoformat(c[:10]) for c in calendar if isinstance(c, str)})
    lo, hi = today - timedelta(days=LOOK_BACK_DAYS), today + timedelta(days=LOOK_AHEAD_DAYS)
    wanted = [d for d in days if lo <= d <= hi]
    events = {ev["id"]: ev for ev in first.get("events", [])}
    for d in wanted:
        if d == today:
            continue
        for ev in get_json(f"{ESPN}/site/v2/sports/soccer/{code}/scoreboard?dates={d:%Y%m%d}").get("events", []):
            events[ev["id"]] = ev
    return sorted((parse_event(e) for e in events.values()), key=lambda e: e["kickoff"])


def split_rounds(events: list[dict]) -> list[list[dict]]:
    """Agrupa en fechas: se corta cuando hay un día entero sin partidos entre medio
    o cuando un equipo vuelve a jugar (fecha de mitad de semana pegada a otra)."""
    rounds, current, teams = [], [], set()
    for e in events:
        day = e["kickoff"].astimezone(TZ).date()
        gap = current and (day - current[-1]["kickoff"].astimezone(TZ).date()).days > 1
        repeat = e["home"]["id"] in teams or e["away"]["id"] in teams
        if current and (gap or repeat):
            rounds.append(current)
            current, teams = [], set()
        current.append(e)
        teams |= {e["home"]["id"], e["away"]["id"]}
    if current:
        rounds.append(current)
    return rounds


# ── Tabla ────────────────────────────────────────────────────────────────────

def espn_standings(data: dict, team_by_espn: dict) -> list[str]:
    """Lista de team_id en orden de posición (data: respuesta de /standings)."""
    groups = data.get("children") or []
    if len(groups) != 1:
        names = ", ".join(g.get("name", "?") for g in groups)
        raise Skip(f"ESPN muestra {len(groups)} grupos ({names}): fase final o tabla por zonas")
    rows, unknown = [], []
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


def espn_team_stats(data: dict, team_by_espn: dict) -> dict:
    """Foto de la tabla por team_id: puntos, partidos, G-E-P, goles y zona.
    La zona solo se guarda con un único grupo: en una tabla por grupos no dice lo que
    se juega en la tabla anual."""
    groups = data.get("children") or []
    out = {}
    for g in groups:
        for e in g["standings"]["entries"]:
            tid = team_by_espn.get(e["team"]["id"])
            if not tid:
                continue
            st = {s["name"]: s.get("value") for s in e["stats"]}
            def num(k):
                v = st.get(k)
                return int(v) if isinstance(v, (int, float)) else None
            row = {"points": num("points"), "played": num("gamesPlayed"), "wins": num("wins"),
                   "draws": num("ties"), "losses": num("losses"),
                   "goalsFor": num("pointsFor"), "goalsAgainst": num("pointsAgainst")}
            row = {k: v for k, v in row.items() if v is not None}
            zone = (e.get("note") or {}).get("description")
            if zone and len(groups) == 1:
                row["zone"] = zone
            if row:
                out[tid] = row
    return out


def manual_standings(league_id: str, today: date, known: set) -> list[str] | None:
    path = MANUAL_DIR / f"{league_id}.json"
    if not path.exists():
        return None
    data = json.loads(path.read_text(encoding="utf-8"))
    fecha = date.fromisoformat(data.get("fecha", "1900-01-01"))
    if (today - fecha).days > 1:
        raise Skip(f"la tabla manual es del {fecha}, está vencida (hace falta una nueva)")
    tabla = data.get("tabla") or []
    bad = [t for t in tabla if t not in known]
    if bad or len(set(tabla)) != len(tabla):
        raise Skip(f"tabla manual con IDs desconocidos o repetidos: {bad}")
    return tabla


# ── Firestore ────────────────────────────────────────────────────────────────

def doc_id(league_id: str, home: str, away: str, kickoff: datetime) -> str:
    return f"{kickoff.astimezone(TZ):%Y-%m-%d}_{league_id}_{home}_{away}"


DIAS = ["lun", "mar", "mié", "jue", "vie", "sáb", "dom"]


def when(ko: datetime) -> str:
    local = ko.astimezone(TZ)
    return f"{DIAS[local.weekday()]} {local:%d/%m %H:%M}"


def publish_round(db, league_id, league, rnd, team_by_espn, teams, today, now, prueba, log, entry):
    """Publica una fecha completa con la tabla de hoy. Devuelve cuántos partidos guardó."""
    known = {tid for tid, t in teams.items() if t.get("tournament") == league_id}
    standings = manual_standings(league_id, today, known)
    fuente = "tabla manual"
    stats = {}   # con tabla manual no hay foto de la tabla: los números de ESPN son de otra tabla
    if standings is None:
        data = get_json(f"{ESPN}/v2/sports/soccer/{league['espnLeague']}/standings")
        standings = espn_standings(data, team_by_espn)
        stats = espn_team_stats(data, team_by_espn)
        fuente = "ESPN"
    n = len(standings)
    if league.get("size") and n != league["size"]:
        raise Skip(f"la tabla tiene {n} equipos y la liga {league['size']}")
    k = top_bottom_count(n, league.get("topBottomCount"))
    pos = {tid: i + 1 for i, tid in enumerate(standings)}
    entry.update(fuente=fuente, equipos=n, primeros_ultimos=k)

    games = []
    for f in rnd:
        if f["postponed"] or f["kickoff"] < now:   # postergado o ya jugado
            continue
        h, a = team_by_espn.get(f["home"]["id"]), team_by_espn.get(f["away"]["id"])
        if not h or not a:
            raise Skip(f"partido con equipo sin vincular: {f['home']['displayName']} vs {f['away']['displayName']}")
        if h not in pos or a not in pos:
            raise Skip(f"{teams[h if h not in pos else a]['name']} juega pero no está en la tabla ({fuente})")
        if is_top_vs_bottom(pos[h], pos[a], n, k):
            games.append((h, a, f["kickoff"], f.get("venue")))

    for h, a, ko, venue in games:
        local = ko.astimezone(TZ)
        log(f"✅ {teams[h]['name']} ({pos[h]}.º) vs {teams[a]['name']} ({pos[a]}.º) — {when(ko)}")
        entry["partidos"].append(f"{teams[h]['name']} ({pos[h]}) vs {teams[a]['name']} ({pos[a]}) {local:%d/%m %H:%M}")
        if not prueba:
            doc = {
                "season": league_id, "homeTeam": h, "visitingTeam": a,
                "homePosition": pos[h], "visitingPosition": pos[a],
                "leagueSize": n, "topBottomCount": k, "date": ko,
            }
            # Para la ficha del duelo; si falta algo, la app oculta esa parte
            if stats.get(h):
                doc["homeStats"] = stats[h]
            if stats.get(a):
                doc["visitingStats"] = stats[a]
            if venue:
                doc["venue"] = venue
            ref = db.collection("game").document(doc_id(league_id, h, a, ko))
            if (ref.get().to_dict() or {}).get("hidden"):
                log(f"🙈 ya existe y está oculto por el administrador: no se vuelve a publicar ({ref.id})")
                continue
            ref.set(doc)
    if not games:
        log(f"— {len(rnd)} partido(s) en la fecha, ninguno de primeros contra últimos")
    return len(games)


def check_published(db, league_id, published_docs, events, team_by_espn, prueba, log, entry):
    """Ajusta los partidos ya publicados: cambios de hora, postergaciones y marcador final."""
    by_pair = {(team_by_espn.get(e["home"]["id"]), team_by_espn.get(e["away"]["id"])): e for e in events}
    for d in published_docs:
        g = d.to_dict() or {}
        ev = by_pair.get((g.get("homeTeam"), g.get("visitingTeam")))
        if ev is None:
            continue   # fuera de lo que se consultó: se deja como está
        if ev["postponed"]:
            log(f"🗑️  postergado, se quita: {d.id}")
            if not prueba:
                d.reference.delete()
        elif ev["result"] is not None:
            hs, vs = ev["result"]
            if hs is None or vs is None:
                log(f"⚠️  terminó pero ESPN no trae el marcador: {d.id}")
            elif (g.get("status"), g.get("homeScore"), g.get("visitingScore")) != ("final", hs, vs):
                log(f"🏁 resultado: {d.id} {hs}-{vs}")
                entry.setdefault("resultados", []).append(f"{d.id} {hs}-{vs}")
                if not prueba:
                    d.reference.update({"homeScore": hs, "visitingScore": vs, "status": "final"})
        elif g.get("date") and abs((g["date"] - ev["kickoff"]).total_seconds()) >= 60:
            log(f"🕑 cambió de hora: {d.id} → {ev['kickoff'].astimezone(TZ):%d/%m %H:%M}")
            if not prueba:
                d.reference.update({"date": ev["kickoff"]})


# ── Main ─────────────────────────────────────────────────────────────────────

def main():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("--prueba", action="store_true", help="no escribe en Firestore")
    ap.add_argument("--anticipacion", type=int, default=3, help="días antes del inicio de la fecha para publicarla")
    ap.add_argument("--liga", action="append", help="procesar solo esta liga (repetible)")
    ap.add_argument("--equipos", metavar="LIGA", help="lista los IDs de equipo de una liga y sale")
    args = ap.parse_args()

    firebase_admin.initialize_app(credentials.Certificate(str(SA_PATH)))
    db = firestore.client()

    if args.equipos:
        for d in sorted(db.collection("team").where(filter=FieldFilter("tournament", "==", args.equipos)).stream(),
                        key=lambda d: d.id):
            print(f"{d.id}: {(d.to_dict() or {}).get('name', '')}")
        return

    now = datetime.now(timezone.utc)
    today = now.astimezone(TZ).date()
    horizon = datetime.combine(today + timedelta(days=args.anticipacion + 1), datetime.min.time(), TZ)

    tournaments = {d.id: d.to_dict() for d in db.collection("tournament").stream()}
    if args.liga:
        tournaments = {k: v for k, v in tournaments.items() if k in args.liga}
    teams = {d.id: d.to_dict() for d in db.collection("team").stream()}
    # Los de hoy en adelante (horarios) y los de los últimos días (marcador final)
    since = datetime.combine(today - timedelta(days=LOOK_BACK_DAYS), datetime.min.time(), TZ)
    published = list(db.collection("game").where(filter=FieldFilter("date", ">=", since)).stream())

    print(f"📅 {today:%d/%m/%Y}: se publican las fechas que empiezan hasta el "
          f"{(horizon - timedelta(days=1)):%d/%m}{' — PRUEBA, no se escribe nada' if args.prueba else ''}\n")

    report = {"fecha": today.isoformat(), "prueba": args.prueba, "ligas": {}, "excepciones": []}
    total = 0
    for league_id, league in sorted(tournaments.items()):
        name = league.get("name", league_id)
        print(f"⚽ {name}")
        log = lambda msg: print(f"   {msg}")
        entry = report["ligas"].setdefault(league_id, {"partidos": []})
        team_by_espn = {t["espnId"]: tid for tid, t in teams.items()
                        if t.get("tournament") == league_id and t.get("espnId")}
        try:
            code = league.get("espnLeague")
            if not code:
                raise Skip("la liga no tiene espnLeague (corre scripts/vincular_espn.py)")
            try:
                events = espn_events(code, today)
            except (urllib.error.URLError, TimeoutError, ValueError, KeyError) as e:
                raise Skip(f"ESPN no respondió los partidos: {e}")

            # 1) Partidos ya publicados: cambios de hora, postergaciones y resultados
            check_published(db, league_id, [d for d in published if (d.to_dict() or {}).get("season") == league_id],
                            events, team_by_espn, args.prueba, log, entry)

            # 2) ¿Hay una fecha por publicar?
            published_until = league.get("fechaPublicada")   # inicio de la última fecha publicada
            rounds = split_rounds(events)
            pending = [i for i, r in enumerate(rounds)
                       if r[-1]["kickoff"] >= now                          # no terminó
                       and r[0]["kickoff"] < horizon                        # empieza pronto
                       and (published_until is None or r[0]["kickoff"] > published_until)]
            if not pending:
                nxt = next((r for r in rounds if r[0]["kickoff"] >= horizon), None)
                msg = (f"— nada que publicar; la próxima fecha empieza el "
                       f"{nxt[0]['kickoff'].astimezone(TZ):%d/%m}" if nxt else "— sin fechas próximas")
                log(msg)
                entry["estado"] = "sin cambios"
                continue
            for i in pending:
                rnd = rounds[i]
                # La tabla debe ser la del cierre de la fecha anterior: si aún se juega, se espera
                prev_end = max((e["kickoff"] for e in rounds[i - 1] if not e["postponed"]), default=None) if i else None
                if prev_end and prev_end + MATCH_DURATION > now:
                    log(f"⏳ la fecha siguiente espera a que termine la anterior ({prev_end.astimezone(TZ):%d/%m %H:%M})")
                    break
                start, end = rnd[0]["kickoff"].astimezone(TZ), rnd[-1]["kickoff"].astimezone(TZ)
                log(f"📋 Fecha del {start:%d/%m} al {end:%d/%m} ({len(rnd)} partidos)")
                if rnd[0]["kickoff"] < now:
                    log("⚠️  ya empezó: se publican solo los partidos que faltan, con la tabla actual")
                total += publish_round(db, league_id, league, rnd, team_by_espn, teams,
                                       today, now, args.prueba, log, entry)
                if not args.prueba:
                    db.collection("tournament").document(league_id).update({"fechaPublicada": rnd[0]["kickoff"]})
            entry["estado"] = "publicada" if entry.get("fuente") else "esperando"
        except Exception as e:   # Skip u otro error: la liga queda para revisión, las demás siguen
            if not isinstance(e, Skip):
                e = f"error inesperado: {type(e).__name__}: {e}"
            print(f"   ⚠️  {e}")
            entry["estado"] = "excepción"
            report["excepciones"].append({"liga": league_id, "nombre": name, "motivo": str(e)})

    print(f"\n✅ {total} partido(s) primeros contra últimos publicados hoy.")
    if report["excepciones"]:
        print(f"⚠️  {len(report['excepciones'])} liga(s) necesitan revisión: "
              f"{[x['liga'] for x in report['excepciones']]}")
    REPORT_PATH.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
