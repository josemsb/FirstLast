"""
Daily match filler.
Lee ligas de Firestore "tournament" y equipos de "team".
Por cada liga: 2 prompts a Gemini → standings → partidos primeros vs últimos
(el 25 % de la tabla, o el número fijado en tournament.topBottomCount).
Escribe resultados en Firestore "game".
"""

import json
import math
import os
import re
import unicodedata
from datetime import datetime, timezone, timedelta
from zoneinfo import ZoneInfo

import firebase_admin
from firebase_admin import credentials, firestore
from google import genai
from google.genai import types

# ── Config ──────────────────────────────────────────────────────────────────

MODEL = "gemini-2.5-flash"

# Primeros/últimos = 25 % de la tabla, redondeado hacia arriba.
# Misma fórmula que la app (model/TopBottomRule.kt).
TOP_BOTTOM_SHARE = 0.25

def top_bottom_count(league_size: int, override=None) -> int:
    if isinstance(override, int) and override > 0:
        return override
    return math.ceil(league_size * TOP_BOTTOM_SHARE)

# ── Firebase ─────────────────────────────────────────────────────────────────

def init_firebase():
    sa_json = os.environ.get("FIREBASE_SERVICE_ACCOUNT")
    cred = credentials.Certificate(json.loads(sa_json)) if sa_json \
        else credentials.ApplicationDefault()
    firebase_admin.initialize_app(cred)
    return firestore.client()

# ── Gemini ────────────────────────────────────────────────────────────────────

def make_gemini_client():
    return genai.Client(api_key=os.environ["GEMINI_API_KEY"])

def call_gemini(client, prompt: str) -> str:
    config = types.GenerateContentConfig(
        tools=[types.Tool(google_search=types.GoogleSearch())],
        temperature=0.0,
        max_output_tokens=4096,
    )
    return client.models.generate_content(
        model=MODEL,
        contents=prompt,
        config=config,
    ).text or ""

# ── Normalización y match de keys ────────────────────────────────────────────

def normalize(text: str) -> str:
    nfkd = unicodedata.normalize("NFKD", text.lower().strip())
    ascii_str = nfkd.encode("ascii", "ignore").decode("ascii")
    return re.sub(r"[^a-z0-9_]", "", ascii_str.replace(" ", "_").replace("-", "_"))

def match_key(ai_name: str, valid_keys: set) -> str | None:
    """Busca el document ID más parecido en la colección team."""
    if ai_name in valid_keys:
        return ai_name

    norm = normalize(ai_name)
    if norm in valid_keys:
        return norm

    # Abreviaturas frecuentes: "U. de Chile" → universidad_de_chile
    norm = re.sub(r"(^|_)u(?=_|$)", r"\1universidad", norm)
    if norm in valid_keys:
        return norm

    for k in valid_keys:
        if normalize(k) == norm:
            return k

    words = [w for w in norm.split("_") if len(w) >= 3]
    if words:
        candidates = [k for k in valid_keys if all(w in normalize(k) for w in words)]
        if len(candidates) == 1:
            return candidates[0]
        if len(candidates) > 1:
            return min(candidates, key=len)

        reverse = [k for k in valid_keys
                   if all(w in norm for w in normalize(k).split("_") if len(w) >= 3)]
        if len(reverse) == 1:
            return reverse[0]

    return None

# ── Extracción de JSON ────────────────────────────────────────────────────────

def extract_json(text: str) -> dict | None:
    text = text.strip()
    if text.startswith("```"):
        nl = text.find("\n")
        text = text[nl + 1:] if nl != -1 else text
    text = text.rstrip("`").strip()
    start = text.find("{")
    if start >= 0:
        text = text[start:]
    try:
        return json.loads(text)
    except json.JSONDecodeError:
        return None

# ── Prompt 1: tabla de posiciones ────────────────────────────────────────────

STANDINGS_PROMPT = """
Eres un extractor de datos deportivos. Fecha hoy: {today}.

Busca en sofascore.com o flashscore.com la tabla de posiciones ACTUAL
de {league_name} (temporada en curso).{hint}

REGLAS:
- Usa SOLO fuentes fechadas en los últimos 7 días
- Si no encuentras fuente reciente devuelve: {{"error": "no_data"}}
- NO uses conocimiento de entrenamiento para inferir posiciones
- Devuelve TODOS los equipos en orden de posición

Devuelve SOLO este JSON sin texto adicional:
{{
  "source_url": "https://...",
  "standings": [
    {{"pos": 1, "team_name": "Nombre del equipo"}},
    {{"pos": 2, "team_name": "Nombre del equipo"}}
  ]
}}
""".strip()

def clean_standings(rows) -> list[dict] | None:
    """Deja la tabla con posiciones enteras 1..n en orden; None si no es coherente."""
    if not isinstance(rows, list):
        return None
    out = []
    for r in rows:
        if not isinstance(r, dict) or not r.get("team_name"):
            return None
        try:
            pos = int(str(r.get("pos")).strip().rstrip("."))
        except ValueError:
            return None
        out.append({"pos": pos, "team_name": str(r["team_name"])})
    out.sort(key=lambda r: r["pos"])
    if [r["pos"] for r in out] != list(range(1, len(out) + 1)):
        return None   # posiciones repetidas o con huecos
    return out

def get_standings(client, league_name: str, today_str: str,
                  standings_hint: str = "") -> list[dict] | None:
    hint = f"\nIMPORTANTE: usa {standings_hint}." if standings_hint else ""
    prompt = STANDINGS_PROMPT.format(league_name=league_name, today=today_str, hint=hint)
    for attempt in range(2):
        data = extract_json(call_gemini(client, prompt))
        standings = clean_standings(data.get("standings")) if data else None
        if standings and len(standings) >= 8:
            print(f"  📊 Tabla obtenida ({len(standings)} equipos) — {data.get('source_url','')}")
            return standings
        print(f"  ⚠️  Intento {attempt + 1} fallido para standings de {league_name}")
    return None

# ── Prompt 2: partidos del día ───────────────────────────────────────────────

MATCH_PROMPT = """
Fecha buscada: {today} ({today_readable}).
Liga: {league_name}

PRIMEROS {k} de la tabla: {top5}
ÚLTIMOS {k} de la tabla: {bottom5}

Busca en sofascore.com o flashscore.com el fixture/calendario de {league_name}
para el día {today}. Necesito TODOS los partidos donde un equipo de los PRIMEROS {k}
juegue contra un equipo de los ÚLTIMOS {k} en esa fecha.

REGLAS CRÍTICAS:
1. La fuente DEBE mostrar el partido con fecha {today} — no otro día
2. Si la fecha en la fuente es distinta de {today}, no lo incluyas
3. Un equipo debe estar en PRIMEROS y el otro en ÚLTIMOS (nunca dos del mismo grupo)
4. Usa los nombres EXACTOS de las listas de arriba
5. Convierte el horario a UTC
6. match_date debe ser la fecha EXACTA que figura en la fuente ({today})

Devuelve SOLO este JSON (lista vacía si no hay partidos):
{{"matches": [{{"home_name": "nombre exacto de la lista", "away_name": "nombre exacto de la lista", "time_utc": "HH:MM", "match_date": "{today}"}}]}}
""".strip()

def find_matches_today(client, league_name: str, top5: list, bottom5: list,
                       today_str: str, today_readable: str) -> list[dict]:
    prompt = MATCH_PROMPT.format(
        league_name    = league_name,
        today          = today_str,
        today_readable = today_readable,
        k              = len(top5),
        top5           = ", ".join(t["team_name"] for t in top5),
        bottom5        = ", ".join(t["team_name"] for t in bottom5),
    )
    for attempt in range(2):
        raw = call_gemini(client, prompt)
        data = extract_json(raw)
        if data is not None:
            matches = data.get("matches")
            if matches is None and data.get("match"):   # formato antiguo
                matches = [data["match"]]
            matches = [m for m in (matches or []) if isinstance(m, dict)]
            if not matches:
                print(f"  ℹ️  Gemini respondió: sin partidos para {league_name}")
            return matches
        print(f"  ⚠️  Intento {attempt + 1} — respuesta no parseable: {raw[:200]}")
    return []

# ── Validación y resolución de keys ──────────────────────────────────────────

def find_entry(name: str, entries: list) -> dict | None:
    norm = normalize(name or "")
    for t in entries:
        if normalize(t["team_name"]) == norm:
            return t
    return None

def validate_and_resolve(match: dict, top5: list, bottom5: list,
                         team_keys: set, today_str: str) -> dict | None:
    match_date = match.get("match_date", "")
    if match_date and match_date != today_str:
        print(f"  ❌ Fecha incorrecta: la IA devolvió partido del {match_date}, se busca {today_str}")
        return None

    home_name = match.get("home_name", "")
    away_name = match.get("away_name", "")

    home_top, home_bottom = find_entry(home_name, top5), find_entry(home_name, bottom5)
    away_top, away_bottom = find_entry(away_name, top5), find_entry(away_name, bottom5)

    # Regla: uno entre los primeros y el otro entre los últimos
    if home_top and away_bottom:
        home_entry, away_entry = home_top, away_bottom
    elif home_bottom and away_top:
        home_entry, away_entry = home_bottom, away_top
    else:
        print(f"  ❌ No cumple primeros vs últimos: '{home_name}' vs '{away_name}'")
        return None

    home_key = match_key(home_name, team_keys) or normalize(home_name)
    away_key = match_key(away_name, team_keys) or normalize(away_name)

    return {
        "home_key": home_key,
        "home_pos": home_entry["pos"],
        "away_key": away_key,
        "away_pos": away_entry["pos"],
        "time_utc": match.get("time_utc", "00:00"),
    }

# ── Escritura en Firestore ────────────────────────────────────────────────────

def write_game(db, league_key: str, game: dict, today_str: str,
               league_size: int, top_bottom: int):
    try:
        h, m = map(int, game["time_utc"].split(":"))
    except ValueError:
        h, m = 0, 0

    y, mo, d = map(int, today_str.split("-"))
    match_dt = datetime(y, mo, d, h, m, 0, tzinfo=timezone.utc)

    # ID determinístico: si el script corre dos veces el mismo día no duplica
    doc_id = f"{today_str}_{league_key}_{game['home_key']}_{game['away_key']}"
    db.collection("game").document(doc_id).set({
        "season"          : league_key,
        "homeTeam"        : game["home_key"],
        "visitingTeam"    : game["away_key"],
        "homePosition"    : game["home_pos"],
        "visitingPosition": game["away_pos"],
        "leagueSize"      : league_size,
        "topBottomCount"  : top_bottom,
        "date"            : match_dt,
    })
    print(f"  ✅ Guardado: {game['home_key']} ({game['home_pos']}) "
          f"vs {game['away_key']} ({game['away_pos']}) — {game['time_utc']} UTC")

# ── Main ──────────────────────────────────────────────────────────────────────

def main():
    db     = init_firebase()
    client = make_gemini_client()

    tz             = ZoneInfo(os.environ.get("APP_TIMEZONE", "America/Lima"))
    days_ahead     = int(os.environ.get("DAYS_AHEAD", "1"))
    target         = datetime.now(tz) + timedelta(days=days_ahead)
    today_str      = target.strftime("%Y-%m-%d")
    today_readable = target.strftime("%-d de %B de %Y")

    print(f"\n📅 Procesando partidos para: {today_str}\n")

    # Leer ligas desde Firestore
    tournaments = {doc.id: doc.to_dict() for doc in db.collection("tournament").stream()}
    print(f"🏆 Ligas en Firestore: {list(tournaments.keys())}")

    # Leer equipos desde Firestore: IDs de todos y agrupados por liga
    all_team_keys = set()
    teams_by_league: dict[str, set] = {}
    for doc in db.collection("team").stream():
        all_team_keys.add(doc.id)
        league = (doc.to_dict() or {}).get("tournament")
        if league:
            teams_by_league.setdefault(league, set()).add(doc.id)
    print(f"👥 Equipos en Firestore: {len(all_team_keys)}\n")

    saved = 0
    for league_key, league_data in tournaments.items():
        league_name = league_data.get("name", league_key)
        print(f"\n⚽ [{league_key}] {league_name}")

        # Prompt 1 — tabla de posiciones
        standings = get_standings(client, league_name, today_str,
                                  league_data.get("standingsHint", ""))
        if not standings:
            print(f"  — Sin tabla disponible, omitiendo")
            continue

        n = len(standings)
        expected = league_data.get("size")
        if expected and n != expected:
            # Una tabla incompleta convierte equipos de mitad de tabla en "últimos"
            print(f"  ❌ La tabla tiene {n} equipos y la liga {expected}: omitiendo (revisa standingsHint)")
            continue
        k = top_bottom_count(n, league_data.get("topBottomCount"))
        if 2 * k > n:
            print(f"  — Tabla con {n} equipos: primeros y últimos se solapan, omitiendo")
            continue
        top5    = standings[:k]
        bottom5 = standings[n - k:]

        # Los nombres se buscan primero entre los equipos de la liga
        team_keys = teams_by_league.get(league_key) or all_team_keys
        missing = [t["team_name"] for t in standings if not match_key(t["team_name"], team_keys)]
        if missing:
            print(f"  ⚠️  Equipos de la tabla que no están en Firestore: {missing}")

        print(f"  PRIMEROS {k}: {[t['team_name'] for t in top5]}")
        print(f"  ÚLTIMOS {k} : {[t['team_name'] for t in bottom5]}")

        # Prompt 2 — partidos del día
        matches = find_matches_today(client, league_name, top5, bottom5,
                                     today_str, today_readable)
        if not matches:
            print(f"  — Sin partido primeros vs últimos hoy")
            continue

        for match in matches:
            print(f"  🔍 Partido encontrado: {match.get('home_name')} vs {match.get('away_name')}")

            # Validar regla + resolver keys de Firestore
            resolved = validate_and_resolve(match, top5, bottom5, team_keys, today_str)
            if not resolved:
                continue

            write_game(db, league_key, resolved, today_str, n, k)
            saved += 1

    print(f"\n✅ Proceso completado — {saved} partido(s) guardado(s) para {today_str}")

if __name__ == "__main__":
    main()
