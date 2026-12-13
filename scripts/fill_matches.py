"""
Agente diario de FirstLast, con Claude.

Por cada liga de Firestore ("tournament") le pide a Claude, que busca en la web,
dos datos: la tabla de posiciones actual y los partidos de los próximos días
con su hora de inicio en UTC. Claude solo reporta hechos; la regla
"primeros contra últimos" la aplica este script (igual que la app), y los
partidos que la cumplen se escriben en Firestore ("game").

Variables de entorno:
  ANTHROPIC_API_KEY           clave de la API de Claude
  FIREBASE_SERVICE_ACCOUNT    JSON de la cuenta de servicio (si no, credenciales por defecto)
  APP_TIMEZONE                zona para decidir qué es "hoy" (por defecto America/Lima)
  DAYS_AHEAD                  días extra a cubrir: 0 = solo hoy, 1 = hoy y mañana (por defecto 1)
  CLAUDE_MODEL                modelo (por defecto claude-opus-5-5)
  CLAUDE_EFFORT               low | medium | high (por defecto medium)
  ONLY_LEAGUES                IDs separados por coma para procesar solo esas ligas
  DRY_RUN=1                   no escribe en Firestore, solo muestra
"""

import json
import math
import os
import sys
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo

import anthropic

# ── Configuración ────────────────────────────────────────────────────────────

MODEL = os.environ.get("CLAUDE_MODEL", "claude-opus-5-5")
EFFORT = os.environ.get("CLAUDE_EFFORT", "medium")
MAX_RESUMES = 6          # reanudaciones por "pause_turn" de la búsqueda web
PARALLEL_LEAGUES = 4     # ligas consultadas a la vez

# Primeros/últimos = 25 % de la tabla, redondeado hacia arriba.
# Misma fórmula que la app (model/TopBottomRule.kt).
TOP_BOTTOM_SHARE = 0.25

SUBMIT_TOOL = "guardar_liga"


def top_bottom_count(league_size: int, override=None) -> int:
    if isinstance(override, int) and override > 0:
        return override
    return math.ceil(league_size * TOP_BOTTOM_SHARE)


def is_top_vs_bottom(home_pos: int, away_pos: int, size: int, k: int) -> bool:
    if k < 1 or 2 * k > size:
        return False
    bottom = range(size - k + 1, size + 1)
    top = range(1, k + 1)
    return (home_pos in top and away_pos in bottom) or (away_pos in top and home_pos in bottom)


# ── Firebase ─────────────────────────────────────────────────────────────────

def init_firestore():
    import firebase_admin
    from firebase_admin import credentials, firestore

    sa_json = os.environ.get("FIREBASE_SERVICE_ACCOUNT")
    cred = credentials.Certificate(json.loads(sa_json)) if sa_json \
        else credentials.ApplicationDefault()
    firebase_admin.initialize_app(cred)
    return firestore.client()


# ── Lo que Claude debe entregar ──────────────────────────────────────────────

LEAGUE_SCHEMA = {
    "type": "object",
    "properties": {
        "standings": {
            "type": "array",
            "description": "Tabla de posiciones completa y actual, en orden.",
            "items": {
                "type": "object",
                "properties": {
                    "pos": {"type": "integer"},
                    "team_name": {"type": "string"},
                    "team_id": {
                        "type": "string",
                        "description": "ID de la lista de equipos dada; cadena vacía si no está.",
                    },
                },
                "required": ["pos", "team_name", "team_id"],
                "additionalProperties": False,
            },
        },
        "fixtures": {
            "type": "array",
            "description": "Todos los partidos de la liga que empiezan dentro de la ventana pedida.",
            "items": {
                "type": "object",
                "properties": {
                    "home_team_id": {"type": "string"},
                    "away_team_id": {"type": "string"},
                    "home_name": {"type": "string"},
                    "away_name": {"type": "string"},
                    "kickoff_utc": {
                        "anyOf": [{"type": "string", "format": "date-time"}, {"type": "null"}],
                        "description": "Inicio en UTC (ISO-8601, terminado en Z); null si la hora no está confirmada.",
                    },
                },
                "required": ["home_team_id", "away_team_id", "home_name", "away_name", "kickoff_utc"],
                "additionalProperties": False,
            },
        },
        "sources": {"type": "array", "items": {"type": "string"}},
        "notes": {"type": "string", "description": "Dudas o advertencias; cadena vacía si no hay."},
    },
    "required": ["standings", "fixtures", "sources", "notes"],
    "additionalProperties": False,
}

TOOLS = [
    {"type": "web_search_20260318", "name": "web_search", "max_uses": 8},
    {"type": "web_fetch_20260318", "name": "web_fetch", "max_uses": 6},
    {
        "name": SUBMIT_TOOL,
        "description": "Entrega la tabla y los partidos encontrados. Llámala una sola vez, al final.",
        "strict": True,
        "input_schema": LEAGUE_SCHEMA,
    },
]

SYSTEM = """\
Eres el investigador de datos de FirstLast, una app de fútbol. Tu trabajo es \
reportar hechos verificados en la web, no opinar ni completar con memoria.

- Usa fuentes actualizadas (sofascore.com, flashscore.com, espn.com, la web oficial \
de la liga). La tabla debe ser la de la fecha de hoy, no la de temporadas anteriores.
- Si una liga está en receso o no hay partidos en la ventana, devuelve fixtures vacío.
- Las horas de inicio van en UTC. Convierte desde la hora local de la fuente con \
cuidado: un partido de noche en América suele caer al día siguiente en UTC.
- Para cada equipo usa el ID de la lista que te doy. Si un equipo no está en la \
lista, deja el ID vacío; no inventes IDs.
- Cuando tengas los datos, llama a la herramienta guardar_liga una sola vez.\
"""

PROMPT = """\
Liga: {name} ({country}). Debe tener {size} equipos en la tabla.{hint}
Hoy es {today} en {tz}.

1. Busca la tabla de posiciones actual completa ({size} equipos).
2. Busca todos los partidos de esta liga que empiezan entre {start_utc} y \
{end_utc} (UTC), con su hora de inicio en UTC.

Equipos conocidos (ID: nombre):
{teams}
"""


@dataclass
class LeagueResult:
    league_id: str
    data: dict | None = None
    error: str | None = None
    searches: int = 0
    usage: dict = field(default_factory=dict)


def ask_claude(client, league_id: str, league: dict, team_names: dict,
               today: str, tz_name: str, start_utc: datetime, end_utc: datetime) -> LeagueResult:
    hint = f"\nIMPORTANTE: usa {league['standingsHint']}." if league.get("standingsHint") else ""
    teams = "\n".join(f"- {tid}: {name}" for tid, name in sorted(team_names.items())) or "(ninguno)"
    prompt = PROMPT.format(
        name=league.get("name", league_id), country=league.get("country", ""),
        size=league.get("size", "?"), hint=hint, today=today, tz=tz_name,
        start_utc=start_utc.strftime("%Y-%m-%dT%H:%MZ"), end_utc=end_utc.strftime("%Y-%m-%dT%H:%MZ"),
        teams=teams,
    )
    messages = [{"role": "user", "content": prompt}]
    result = LeagueResult(league_id)
    container = None
    nudged = False

    for _ in range(MAX_RESUMES + 2):
        kwargs = dict(
            model=MODEL,
            max_tokens=16000,
            system=SYSTEM,
            tools=TOOLS,
            messages=messages,
            output_config={"effort": EFFORT},
            # Si un filtro de seguridad rechaza la petición, la API la reintenta con otro modelo
            betas=["server-side-fallback-2026-07-01"],
            fallbacks="default",
        )
        if container:
            kwargs["container"] = container
        try:
            response = client.beta.messages.create(**kwargs)
        except anthropic.RateLimitError as e:
            result.error = f"límite de uso de la API: {e}"
            return result
        except anthropic.APIStatusError as e:
            result.error = f"error de la API ({e.status_code}): {e.message}"
            return result
        except anthropic.APIConnectionError as e:
            result.error = f"sin conexión con la API: {e}"
            return result

        u = response.usage
        result.usage["input"] = result.usage.get("input", 0) + (u.input_tokens or 0)
        result.usage["output"] = result.usage.get("output", 0) + (u.output_tokens or 0)
        stu = getattr(u, "server_tool_use", None)
        result.searches += getattr(stu, "web_search_requests", 0) or 0
        if getattr(response, "container", None):
            container = response.container.id

        submit = next((b for b in response.content
                       if b.type == "tool_use" and b.name == SUBMIT_TOOL), None)
        if submit:
            result.data = submit.input if isinstance(submit.input, dict) else json.loads(submit.input)
            return result

        if response.stop_reason == "refusal":
            result.error = "Claude rechazó la petición"
            return result
        if response.stop_reason == "max_tokens":
            result.error = "respuesta cortada por max_tokens"
            return result

        messages.append({"role": "assistant", "content": response.content})
        if response.stop_reason == "pause_turn":
            continue   # la búsqueda web pausó: se reenvía tal cual y sigue
        if nudged:
            break
        # Terminó sin entregar los datos: se le pide una vez más
        messages.append({"role": "user", "content": f"Entrega ahora los datos con la herramienta {SUBMIT_TOOL}."})
        nudged = True

    result.error = result.error or "Claude no entregó los datos"
    return result


# ── Validación (todo lo que decide qué se guarda está aquí, no en el modelo) ─

def parse_kickoff(value) -> datetime | None:
    if not isinstance(value, str) or not value:
        return None
    try:
        dt = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return None
    if dt.tzinfo is None:
        return None   # sin zona horaria no se puede saber la hora real
    return dt.astimezone(timezone.utc)


def clean_standings(rows, known_ids: set) -> list[dict] | None:
    """Tabla con posiciones 1..n en orden; None si no es coherente."""
    if not isinstance(rows, list):
        return None
    out = []
    for r in rows:
        if not isinstance(r, dict) or not r.get("team_name") or not isinstance(r.get("pos"), int):
            return None
        tid = r.get("team_id") or ""
        out.append({"pos": r["pos"], "team_name": r["team_name"],
                    "team_id": tid if tid in known_ids else ""})
    out.sort(key=lambda r: r["pos"])
    if [r["pos"] for r in out] != list(range(1, len(out) + 1)):
        return None
    return out


def select_games(data: dict, league: dict, known_ids: set,
                 start_utc: datetime, end_utc: datetime, log) -> list[dict] | None:
    """Partidos que cumplen la regla, listos para guardar. None si la liga se omite."""
    standings = clean_standings(data.get("standings"), known_ids)
    if not standings:
        log("❌ Tabla incoherente (posiciones repetidas o con huecos), se omite")
        return None
    n = len(standings)
    expected = league.get("size")
    if expected and n != expected:
        log(f"❌ La tabla tiene {n} equipos y la liga {expected}, se omite (revisa standingsHint)")
        return None

    k = top_bottom_count(n, league.get("topBottomCount"))
    if 2 * k > n:
        log(f"❌ Con {n} equipos los primeros y los últimos se solapan, se omite")
        return None
    pos_by_id = {r["team_id"]: r["pos"] for r in standings if r["team_id"]}
    unknown = [r["team_name"] for r in standings if not r["team_id"]]
    if unknown:
        log(f"⚠️  Equipos de la tabla que no están en Firestore: {unknown}")
    log(f"PRIMEROS {k}: {[r['team_name'] for r in standings[:k]]}")
    log(f"ÚLTIMOS {k} : {[r['team_name'] for r in standings[n - k:]]}")

    games = []
    for f in data.get("fixtures") or []:
        label = f"{f.get('home_name')} vs {f.get('away_name')}"
        home, away = f.get("home_team_id"), f.get("away_team_id")
        if home not in pos_by_id or away not in pos_by_id:
            continue   # equipo desconocido: no se inventa un ID
        hp, ap = pos_by_id[home], pos_by_id[away]
        if not is_top_vs_bottom(hp, ap, n, k):
            continue
        kickoff = parse_kickoff(f.get("kickoff_utc"))
        if kickoff is None:
            log(f"⚠️  {label}: sin hora confirmada, se omite por ahora")
            continue
        if not (start_utc <= kickoff < end_utc):
            log(f"⚠️  {label}: {kickoff:%Y-%m-%d %H:%M} UTC fuera de la ventana, se omite")
            continue
        games.append({"home": home, "away": away, "home_pos": hp, "away_pos": ap,
                      "kickoff": kickoff, "size": n, "k": k})
    return games


# ── Escritura en Firestore ───────────────────────────────────────────────────

def doc_id(league_id: str, g: dict, tz) -> str:
    local_day = g["kickoff"].astimezone(tz).strftime("%Y-%m-%d")
    return f"{local_day}_{league_id}_{g['home']}_{g['away']}"


def sync_league(db, league_id: str, games: list[dict], existing: list, tz, dry_run: bool, log):
    """Deja en Firestore exactamente estos partidos de la liga dentro de la ventana."""
    keep = set()
    for g in games:
        did = doc_id(league_id, g, tz)
        keep.add(did)
        log(f"✅ {g['home']} ({g['home_pos']}) vs {g['away']} ({g['away_pos']}) — "
            f"{g['kickoff'].astimezone(tz):%d/%m %H:%M} hora local")
        if not dry_run:
            db.collection("game").document(did).set({
                "season": league_id,
                "homeTeam": g["home"],
                "visitingTeam": g["away"],
                "homePosition": g["home_pos"],
                "visitingPosition": g["away_pos"],
                "leagueSize": g["size"],
                "topBottomCount": g["k"],
                "date": g["kickoff"],
            })
    # Partidos que ya no cumplen la regla (cambió la tabla o el horario)
    for doc in existing:
        if doc.id not in keep:
            log(f"🗑️  Ya no cumple la regla, se quita: {doc.id}")
            if not dry_run:
                doc.reference.delete()


# ── Main ─────────────────────────────────────────────────────────────────────

def main():
    sys.stdout.reconfigure(encoding="utf-8")
    dry_run = os.environ.get("DRY_RUN") == "1"
    tz_name = os.environ.get("APP_TIMEZONE", "America/Lima")
    tz = ZoneInfo(tz_name)
    days_ahead = int(os.environ.get("DAYS_AHEAD", "1"))

    now_local = datetime.now(tz)
    start_local = now_local.replace(hour=0, minute=0, second=0, microsecond=0)
    start_utc = start_local.astimezone(timezone.utc)
    end_utc = (start_local + timedelta(days=days_ahead + 1)).astimezone(timezone.utc)
    today = start_local.strftime("%Y-%m-%d")

    db = init_firestore()
    client = anthropic.Anthropic()

    tournaments = {d.id: d.to_dict() for d in db.collection("tournament").stream()}
    only = {x.strip() for x in os.environ.get("ONLY_LEAGUES", "").split(",") if x.strip()}
    if only:
        tournaments = {k: v for k, v in tournaments.items() if k in only}

    names_by_league: dict[str, dict] = {}
    for d in db.collection("team").stream():
        t = d.to_dict() or {}
        if t.get("tournament"):
            names_by_league.setdefault(t["tournament"], {})[d.id] = t.get("name", d.id)

    print(f"📅 Ventana: {today} y {days_ahead} día(s) más "
          f"({start_utc:%Y-%m-%d %H:%M} a {end_utc:%Y-%m-%d %H:%M} UTC)")
    print(f"🤖 Modelo: {MODEL} (esfuerzo {EFFORT}){' — DRY RUN' if dry_run else ''}")
    print(f"🏆 Ligas: {sorted(tournaments)}\n")

    # Partidos ya guardados en la ventana, para quitar los que dejen de cumplir
    from google.cloud.firestore_v1.base_query import FieldFilter
    in_window = list(db.collection("game")
                     .where(filter=FieldFilter("date", ">=", start_utc))
                     .where(filter=FieldFilter("date", "<", end_utc)).stream())

    with ThreadPoolExecutor(PARALLEL_LEAGUES) as pool:
        futures = {
            lid: pool.submit(ask_claude, client, lid, league, names_by_league.get(lid, {}),
                             today, tz_name, start_utc, end_utc)
            for lid, league in tournaments.items()
        }

    saved, failed, searches, tok_in, tok_out = 0, [], 0, 0, 0
    for lid, league in sorted(tournaments.items()):
        res = futures[lid].result()
        searches += res.searches
        tok_in += res.usage.get("input", 0)
        tok_out += res.usage.get("output", 0)
        print(f"\n⚽ [{lid}] {league.get('name', lid)} — {res.searches} búsquedas")
        log = lambda msg: print(f"  {msg}")
        if res.error:
            log(f"❌ {res.error}")
            failed.append(lid)
            continue
        if res.data.get("notes"):
            log(f"📝 {res.data['notes']}")
        games = select_games(res.data, league, set(names_by_league.get(lid, {})), start_utc, end_utc, log)
        if games is None:
            failed.append(lid)
            continue   # sin datos fiables no se toca lo que ya hay
        if not games:
            log("— Sin partidos primeros vs últimos en la ventana")
        existing = [d for d in in_window if (d.to_dict() or {}).get("season") == lid]
        sync_league(db, lid, games, existing, tz, dry_run, log)
        saved += len(games)

    print(f"\n✅ {saved} partido(s) guardado(s). Búsquedas: {searches}. "
          f"Tokens: {tok_in:,} entrada / {tok_out:,} salida.")
    if failed:
        print(f"⚠️  Ligas sin actualizar: {failed}")
    # Falla el job solo si no se pudo procesar ninguna liga (p. ej. clave inválida)
    if tournaments and len(failed) == len(tournaments):
        sys.exit(1)


if __name__ == "__main__":
    main()
