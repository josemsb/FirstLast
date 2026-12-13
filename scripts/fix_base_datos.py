"""
Completa y corrige los datos de Firestore (temporada 2026):

  tournament.size      → número de equipos de la liga
  team.tournament      → ID de la liga a la que pertenece el equipo
  team.country         → país de su liga (antes había ciudades o vacío;
                         si era una ciudad, pasa a team.city)
  team.stadim          → se elimina (campo mal escrito) y se corrigen
                         estadios equivocados

Uso:
  python scripts/fix_base_datos.py --dry-run   # muestra los cambios
  python scripts/fix_base_datos.py             # los aplica

Es idempotente: correrlo dos veces no cambia nada la segunda vez.
"""

import argparse
import sys
from pathlib import Path

import firebase_admin
from firebase_admin import credentials, firestore

sys.stdout.reconfigure(encoding="utf-8")

SA_PATH = Path(__file__).parent / "serviceAccount.json"

# Número de equipos por liga (temporada 2026).
# Argentina: 30 equipos en dos zonas de 15 (en 2027 se eliminan las zonas).
LEAGUE_SIZES = {
    "bundesliga":       18,
    "liga_argentina":   30,
    "liga_brasilera":   20,
    "liga_chilena":     16,
    "liga_colombiana":  20,
    "liga_ecuatoriana": 16,
    "liga_espanola":    20,
    "liga_mexicana":    18,
    "liga_peruana":     18,
    "liga_uruguaya":    16,
    "ligue_1":          18,
    "premier_league":   20,
    "serie_a":          20,
}

# Liga de cada equipo. Incluye equipos que hoy juegan en segunda
# (por ejemplo Empoli o Monza), asociados a la liga en la que se cargaron.
TEAMS_BY_LEAGUE = {
    "liga_peruana": [
        "adt", "alianza_atletico", "alianza_lima", "alianza_universidad", "atletico_grau",
        "ayacucho_fc", "binacional", "chankas_cyc", "cienciano", "comerciantes_unidos",
        "cusco_fc", "deportivo_garcilaso", "juan_pablo_ii", "los_chankas", "melgar",
        "sport_boys", "sport_huancayo", "sporting_cristal", "universitario", "utc",
    ],
    "liga_argentina": [
        "aldosivi", "argentinos_juniors", "atletico_tucuman", "banfield", "barracas_central",
        "belgrano", "boca_juniors", "defensa_y_justicia", "deportivo_riestra", "estudiantes",
        "gimnasia", "gimnasia_esgrima", "godoy_cruz", "huracan", "independiente",
        "independiente_avellaneda", "instituto", "lanus", "newells_old_boys", "platense",
        "racing_club", "river_plate", "rosario_central", "san_lorenzo", "san_martin_san_juan",
        "sarmiento", "sarmiento_junin", "talleres", "tigre", "union", "velez_sarsfield",
    ],
    "liga_brasilera": [
        "atletico_mineiro", "atletico_paranaense", "bahia", "botafogo", "bragantino", "ceara",
        "corinthians", "coritiba", "cruzeiro", "cuiaba", "flamengo", "fluminense", "goias",
        "gremio", "internacional", "juventude", "mirassol", "palmeiras", "santos", "sao_paulo",
        "sport_recife", "vasco_da_gama", "vitoria",
    ],
    "liga_colombiana": [
        "aguilas_doradas", "alianza_fc", "america_de_cali", "atletico_bucaramanga",
        "atletico_nacional", "boyaca_chico", "cucuta_deportivo", "deportes_tolima",
        "deportivo_cali", "deportivo_pasto", "deportivo_pereira", "envigado", "fortaleza",
        "independiente_medellin", "internacional_bogota", "jaguares", "junior", "la_equidad",
        "llaneros", "millonarios", "once_caldas", "patriotas", "santa_fe",
    ],
    "liga_ecuatoriana": [
        "aucas", "barcelona_sc", "cumbaya", "delfin", "deportivo_cuenca", "el_nacional",
        "emelec", "guayaquil_city", "imbabura", "independiente_del_valle", "leones_del_norte",
        "libertad_fc", "liga_de_quito", "macara", "manta_fc", "mushuc_runa", "orense",
        "tecnico_universitario", "universidad_catolica",
    ],
    "liga_mexicana": [
        "america", "atlas", "atletico_san_luis", "cruz_azul", "guadalajara", "juarez", "leon",
        "mazatlan", "monterrey", "necaxa", "pachuca", "puebla", "pumas", "queretaro",
        "santos_laguna", "tigres", "tijuana", "toluca",
    ],
    "liga_espanola": [
        "alaves", "athletic_club", "atletico_madrid", "barcelona", "betis", "celta_de_vigo",
        "elche", "getafe", "girona", "levante", "osasuna", "rayo_vallecano", "rcd_espanol",
        "rcd_mallorca", "real_madrid", "real_oviedo", "real_sociedad", "sevilla", "valencia",
        "villarreal",
    ],
    "premier_league": [
        "arsenal", "aston_villa", "bournemouth", "brentford", "brighton", "burnley", "chelsea",
        "crystal_palace", "everton", "fulham", "leeds_united", "liverpool", "manchester_city",
        "manchester_united", "newcastle_united", "nottingham_forest", "sunderland",
        "tottenham_hotspur", "west_ham_united", "wolves",
    ],
    "serie_a": [
        "atalanta", "bologna", "cagliari", "como", "cremonese", "empoli", "fiorentina", "genoa",
        "hellas_verona", "inter", "juventus", "lazio", "lecce", "milano", "monza", "napoli",
        "parma", "pisa", "roma", "salernitana", "sassuolo", "spezia", "torino", "udinese",
    ],
    "ligue_1": [
        "angers", "auxerre", "brest", "clermont", "le_havre", "lens", "lille", "lorient", "lyon",
        "marseille", "metz", "monaco", "nantes", "nice", "paris_fc", "paris_saint_germain",
        "reims", "rennes", "stade_brestois", "strasbourg", "toulouse",
    ],
    "bundesliga": [
        "bayer_leverkusen", "bayern_munich", "borussia_dortmund", "borussia_monchengladbach",
        "eintracht_frankfurt", "fc_augsburg", "fc_cologne", "hamburg_sv", "heidenheim",
        "mainz_05", "rb_leipzig", "sc_freiburg", "st_pauli", "stuttgart", "tsg_hoffenheim",
        "union_berlin", "werder_bremen", "wolfsburg",
    ],
}

# Estadios que estaban mal cargados
STADIUM_FIXES = {
    "valencia":   "Estadio de Mestalla",       # tenía "RCDE Stadium" en el campo 'stadim'
    "villarreal": "Estadio de la Cerámica",    # tenía el estadio del Sevilla
}

# Ciudades mal escritas (venían en el campo 'country')
CITY_FIXES = {"Ejche": "Elche", "Mallorca": "Palma"}

# Equipos que parecen duplicados: solo se informan, no se tocan
POSSIBLE_DUPLICATES = [
    ("chankas_cyc", "los_chankas"),
    ("brest", "stade_brestois"),
    ("sarmiento", "sarmiento_junin"),
    ("gimnasia", "gimnasia_esgrima"),
]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    firebase_admin.initialize_app(credentials.Certificate(str(SA_PATH)))
    db = firestore.client()

    tournaments = {d.id: d.to_dict() for d in db.collection("tournament").stream()}
    teams       = {d.id: d.to_dict() for d in db.collection("team").stream()}

    league_of = {t: lg for lg, ids in TEAMS_BY_LEAGUE.items() for t in ids}
    repeated = [t for lg, ids in TEAMS_BY_LEAGUE.items() for t in ids
                if sum(t in other for other in TEAMS_BY_LEAGUE.values()) > 1]
    assert not repeated, f"Equipos en más de una liga: {repeated}"
    assert set(LEAGUE_SIZES) == set(tournaments), "LEAGUE_SIZES no coincide con 'tournament'"

    changes = []   # (ref, update)

    for lid, data in tournaments.items():
        if data.get("size") != LEAGUE_SIZES[lid]:
            changes.append((db.collection("tournament").document(lid), {"size": LEAGUE_SIZES[lid]}))

    unassigned = []
    for tid, data in teams.items():
        update = {}
        # el mapa manda; si el equipo no está en él, se respeta la liga ya guardada
        league = league_of.get(tid) or (data.get("tournament") if data.get("tournament") in tournaments else None)
        if league is None:
            unassigned.append(tid)
        else:
            if data.get("tournament") != league:
                update["tournament"] = league
            country = tournaments[league].get("country", "")
            old = data.get("country")
            if old != country:
                update["country"] = country
                # si en 'country' había una ciudad, se conserva como ciudad
                if old and old not in {t.get("country") for t in tournaments.values()} and not data.get("city"):
                    update["city"] = CITY_FIXES.get(old, old)
        if tid in STADIUM_FIXES and data.get("stadium") != STADIUM_FIXES[tid]:
            update["stadium"] = STADIUM_FIXES[tid]
        if "stadim" in data:
            update["stadim"] = firestore.DELETE_FIELD
        if update:
            changes.append((db.collection("team").document(tid), update))

    for ref, update in changes:
        shown = {k: ("<borrar>" if v is firestore.DELETE_FIELD else v) for k, v in update.items()}
        print(f"  {ref.parent.id}/{ref.id}: {shown}")

    print(f"\nCambios: {len(changes)} documentos")
    if unassigned:
        print(f"⚠️  Equipos sin liga asignada: {', '.join(sorted(unassigned))}")
    unknown = sorted(set(league_of) - set(teams))
    if unknown:
        print(f"⚠️  En el mapa pero no en Firestore: {', '.join(unknown)}")

    print("\nEquipos por liga en Firestore (vs tamaño real):")
    for lid in sorted(tournaments):
        n = sum(1 for t, d in teams.items() if (league_of.get(t) or d.get("tournament")) == lid)
        flag = "" if n >= LEAGUE_SIZES[lid] else "  ← faltan equipos"
        print(f"  {lid:18} {n:3} / {LEAGUE_SIZES[lid]}{flag}")

    print("\nPosibles duplicados (no se tocan):")
    for a, b in POSSIBLE_DUPLICATES:
        print(f"  {a} ({teams.get(a, {}).get('name')}) ↔ {b} ({teams.get(b, {}).get('name')})")

    if args.dry_run:
        print("\n(dry-run: no se escribió nada)")
        return

    batch = db.batch()
    for ref, update in changes:
        batch.update(ref, update)
    batch.commit()
    print(f"\n✅ Aplicados {len(changes)} cambios")


if __name__ == "__main__":
    main()
