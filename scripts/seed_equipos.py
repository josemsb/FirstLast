"""
Crea equipos nuevos en la colección `team` (temporada 2026):
  - Chile (Liga de Primera) y Uruguay (Liga AUF Uruguaya): ligas completas.
  - Argentina: los que faltaban (Central Córdoba y los ascendidos
    Gimnasia de Mendoza y Estudiantes de Río Cuarto).

Algunos nombres ya existen como otros equipos (Everton, Liverpool,
Universidad Católica, Racing), por eso esos IDs llevan un sufijo.

Uso:
  python scripts/seed_equipos.py --dry-run
  python scripts/seed_equipos.py

No sobrescribe equipos que ya existan.
"""

import argparse
import sys
from pathlib import Path

import firebase_admin
from firebase_admin import credentials, firestore

sys.stdout.reconfigure(encoding="utf-8")

SA_PATH = Path(__file__).parent / "serviceAccount.json"

# id: (nombre, ciudad)
TEAMS = {
    "liga_chilena": ("Chile", {
        "audax_italiano":             ("Audax Italiano", "Santiago"),
        "cobresal":                   ("Cobresal", "El Salvador"),
        "colo_colo":                  ("Colo-Colo", "Santiago"),
        "coquimbo_unido":             ("Coquimbo Unido", "Coquimbo"),
        "deportes_concepcion":        ("Deportes Concepción", "Concepción"),
        "deportes_la_serena":         ("Deportes La Serena", "La Serena"),
        "deportes_limache":           ("Deportes Limache", "Limache"),
        "everton_vina":               ("Everton de Viña del Mar", "Viña del Mar"),
        "huachipato":                 ("Huachipato", "Talcahuano"),
        "nublense":                   ("Ñublense", "Chillán"),
        "ohiggins":                   ("O'Higgins", "Rancagua"),
        "palestino":                  ("Palestino", "Santiago"),
        "union_la_calera":            ("Unión La Calera", "La Calera"),
        "universidad_catolica_chile": ("Universidad Católica", "Santiago"),
        "universidad_de_chile":       ("Universidad de Chile", "Santiago"),
        "universidad_de_concepcion":  ("Universidad de Concepción", "Concepción"),
    }),
    "liga_uruguaya": ("Uruguay", {
        "albion":                 ("Albion", "Montevideo"),
        "boston_river":           ("Boston River", "Montevideo"),
        "central_espanol":        ("Central Español", "Montevideo"),
        "cerro":                  ("Cerro", "Montevideo"),
        "cerro_largo":            ("Cerro Largo", "Melo"),
        "danubio":                ("Danubio", "Montevideo"),
        "defensor_sporting":      ("Defensor Sporting", "Montevideo"),
        "deportivo_maldonado":    ("Deportivo Maldonado", "Maldonado"),
        "juventud_las_piedras":   ("Juventud de Las Piedras", "Las Piedras"),
        "liverpool_montevideo":   ("Liverpool", "Montevideo"),
        "montevideo_city_torque": ("Montevideo City Torque", "Montevideo"),
        "montevideo_wanderers":   ("Montevideo Wanderers", "Montevideo"),
        "nacional_montevideo":    ("Nacional", "Montevideo"),
        "penarol":                ("Peñarol", "Montevideo"),
        "progreso":               ("Progreso", "Montevideo"),
        "racing_montevideo":      ("Racing Club de Montevideo", "Montevideo"),
    }),
    "liga_argentina": ("Argentina", {
        "central_cordoba":        ("Central Córdoba", "Santiago del Estero"),
        "gimnasia_mendoza":       ("Gimnasia y Esgrima de Mendoza", "Mendoza"),
        "estudiantes_rio_cuarto": ("Estudiantes de Río Cuarto", "Río Cuarto"),
    }),
}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    firebase_admin.initialize_app(credentials.Certificate(str(SA_PATH)))
    db = firestore.client()
    existing = {d.id for d in db.collection("team").stream()}

    batch, created = db.batch(), 0
    for league, (country, teams) in TEAMS.items():
        print(f"\n⚽ {league}: {len(teams)} equipos")
        for tid, (name, city) in teams.items():
            if tid in existing:
                print(f"  = {tid} ya existe, no se toca")
                continue
            doc = {"name": name, "country": country, "city": city,
                   "stadium": "", "tournament": league}
            print(f"  + team/{tid}: {name} ({city})")
            batch.set(db.collection("team").document(tid), doc)
            created += 1

    if args.dry_run:
        print(f"\n(dry-run) Se crearían {created} equipos")
        return
    batch.commit()
    print(f"\n✅ Creados {created} equipos")


if __name__ == "__main__":
    main()
