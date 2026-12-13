"""
Sube los logos de equipos y ligas a Firebase Storage y guarda su URL
en el campo `logoUrl` de cada documento de Firestore.

  logos/teams/<id>.png    →  team/<id>.logoUrl
  logos/leagues/<id>.png  →  tournament/<id>.logoUrl

El nombre del archivo debe ser el ID del documento (ej: alianza_lima.png).

Uso:
  python scripts/upload_logos.py              # sube todo
  python scripts/upload_logos.py --dry-run    # solo muestra qué haría
  python scripts/upload_logos.py alianza_lima # sube solo esos IDs

Volver a subir un logo lo reemplaza y genera una URL nueva, así la app
no se queda con la imagen vieja en caché.
"""

import argparse
import sys
import uuid
from pathlib import Path
from urllib.parse import quote

import firebase_admin
from firebase_admin import credentials, firestore, storage

sys.stdout.reconfigure(encoding="utf-8")

BASE_DIR  = Path(__file__).parent
ROOT_DIR  = BASE_DIR.parent
SA_PATH   = BASE_DIR / "serviceAccount.json"
LOGOS_DIR = ROOT_DIR / "logos"
BUCKET    = "firstlast-66223.firebasestorage.app"

# carpeta local → (colección de Firestore, carpeta en Storage)
KINDS = {
    "teams":   ("team",       "logos/teams"),
    "leagues": ("tournament", "logos/leagues"),
}

CACHE_CONTROL = "public, max-age=31536000"   # 1 año: la URL cambia si cambia el logo


def init_firebase():
    if not SA_PATH.exists():
        raise FileNotFoundError(f"No se encontró {SA_PATH}")
    firebase_admin.initialize_app(
        credentials.Certificate(str(SA_PATH)),
        {"storageBucket": BUCKET},
    )
    return firestore.client(), storage.bucket()


def download_url(blob_path: str, token: str) -> str:
    """URL pública con token, igual a la que genera la consola de Firebase."""
    return (f"https://firebasestorage.googleapis.com/v0/b/{BUCKET}/o/"
            f"{quote(blob_path, safe='')}?alt=media&token={token}")


def upload(bucket, local: Path, blob_path: str) -> str:
    token = str(uuid.uuid4())
    blob = bucket.blob(blob_path)
    blob.metadata = {"firebaseStorageDownloadTokens": token}
    blob.cache_control = CACHE_CONTROL
    blob.upload_from_filename(str(local), content_type="image/png")
    return download_url(blob_path, token)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("ids", nargs="*", help="IDs a subir (por defecto, todos)")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    only = set(args.ids)

    db, bucket = init_firebase()
    if not args.dry_run and not bucket.exists():
        raise SystemExit(f"❌ El bucket {BUCKET} no existe: activa Storage en la consola de Firebase.")

    uploaded, skipped = 0, []
    for kind, (collection, folder) in KINDS.items():
        existing = {d.id for d in db.collection(collection).stream()}
        files = sorted((LOGOS_DIR / kind).glob("*.png"))
        print(f"\n📁 {kind}: {len(files)} archivos, {len(existing)} documentos en '{collection}'")

        for f in files:
            doc_id = f.stem
            if only and doc_id not in only:
                continue
            if doc_id not in existing:
                skipped.append(f"{kind}/{f.name}")
                continue
            if args.dry_run:
                print(f"  · subiría {f.name} → {collection}/{doc_id}")
            else:
                url = upload(bucket, f, f"{folder}/{f.name}")
                db.collection(collection).document(doc_id).update({"logoUrl": url})
                print(f"  ✅ {collection}/{doc_id}")
            uploaded += 1

        missing = sorted(existing - {f.stem for f in files})
        if missing and not only:
            print(f"  ⚠️  Sin logo ({len(missing)}): {', '.join(missing)}")

    if skipped:
        print(f"\n⚠️  Archivos sin documento en Firestore (no se subieron): {', '.join(skipped)}")
    print(f"\n{'Se subirían' if args.dry_run else 'Subidos'}: {uploaded}")


if __name__ == "__main__":
    main()
