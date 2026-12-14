"""
Partidos reportados como errados por los usuarios de la app, y ocultarlos.

    python scripts/reportes.py                 # reportes sin revisar, agrupados por partido
    python scripts/reportes.py --ocultar ID    # oculta el partido y marca sus reportes como revisados
    python scripts/reportes.py --mostrar ID    # vuelve a mostrar un partido oculto
    python scripts/reportes.py --descartar ID  # el partido está bien: marca sus reportes como revisados

ID es el del documento del partido, p. ej. 2026-12-19_premier_league_arsenal_wolves.
Ocultar no borra nada: el partido queda con `hidden: true` y la app deja de mostrarlo
(y de avisar de él) la próxima vez que se abre o se refresca.
"""

import argparse
import sys
from collections import defaultdict
from pathlib import Path
from zoneinfo import ZoneInfo

import firebase_admin
from firebase_admin import credentials, firestore
from google.cloud.firestore_v1.base_query import FieldFilter

SA_PATH = Path(__file__).parent / "serviceAccount.json"
TZ = ZoneInfo("America/Lima")


def reports_of(db, game_id):
    return list(db.collection("report").where(filter=FieldFilter("gameId", "==", game_id)).stream())


def mark_reviewed(db, docs, outcome):
    batch = db.batch()
    for d in docs:
        batch.update(d.reference, {"reviewed": True, "outcome": outcome})
    batch.commit()


def describe(db, game_id, cache={}):
    g = db.collection("game").document(game_id).get()
    if not g.exists:
        return None, "(el partido ya no existe: se quitó o postergó)"
    d = g.to_dict()
    def team(tid):
        if tid not in cache:
            cache[tid] = (db.collection("team").document(tid).get().to_dict() or {}).get("name", tid)
        return cache[tid]
    when = d["date"].astimezone(TZ).strftime("%d/%m %H:%M") if d.get("date") else "?"
    text = (f"{team(d.get('homeTeam'))} ({d.get('homePosition')}.º) vs "
            f"{team(d.get('visitingTeam'))} ({d.get('visitingPosition')}.º) · {d.get('season')} · {when}")
    return d, text


def list_pending(db):
    pending = [r for r in db.collection("report").stream() if not (r.to_dict() or {}).get("reviewed")]
    if not pending:
        print("Sin partidos reportados pendientes.")
        return
    by_game = defaultdict(list)
    for r in pending:
        by_game[r.to_dict().get("gameId", "?")].append(r.to_dict())
    print(f"🚩 {len(by_game)} partido(s) reportado(s), {len(pending)} reporte(s) sin revisar\n")
    for gid, items in sorted(by_game.items(), key=lambda kv: -len(kv[1])):
        game, text = describe(db, gid)
        state = " · YA OCULTO" if game and game.get("hidden") else ""
        print(f"• {text} · {len(items)} reporte(s){state}")
        print(f"  ID: {gid}")
        for it in sorted(items, key=lambda x: str(x.get("createdAt") or "")):
            at = it["createdAt"].astimezone(TZ).strftime("%d/%m %H:%M") if it.get("createdAt") else "?"
            comment = (it.get("comment") or "").strip() or "(sin comentario)"
            print(f"    - {at} · v{it.get('appVersion', '?')} · {comment}")
        print()


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser(description="Partidos reportados como errados")
    g = ap.add_mutually_exclusive_group()
    g.add_argument("--ocultar", metavar="ID", help="oculta el partido en la app")
    g.add_argument("--mostrar", metavar="ID", help="vuelve a mostrar un partido oculto")
    g.add_argument("--descartar", metavar="ID", help="el partido está bien: cierra sus reportes")
    args = ap.parse_args()

    firebase_admin.initialize_app(credentials.Certificate(str(SA_PATH)))
    db = firestore.client()

    gid = args.ocultar or args.mostrar or args.descartar
    if not gid:
        list_pending(db)
        return
    ref = db.collection("game").document(gid)
    if not args.descartar and not ref.get().exists:
        sys.exit(f"No existe el partido {gid}")
    _, text = describe(db, gid)
    reps = [r for r in reports_of(db, gid) if not (r.to_dict() or {}).get("reviewed")]
    if args.ocultar:
        ref.update({"hidden": True})
        mark_reviewed(db, reps, "oculto")
        print(f"🙈 Oculto: {text}\n   {len(reps)} reporte(s) cerrado(s). Para revertir: --mostrar {gid}")
    elif args.mostrar:
        ref.update({"hidden": firestore.DELETE_FIELD})
        print(f"👁️ Visible de nuevo: {text}")
    else:
        mark_reviewed(db, reps, "descartado")
        print(f"✔️ {len(reps)} reporte(s) cerrado(s) sin ocultar: {text}")


if __name__ == "__main__":
    main()
