#!/usr/bin/env bash
# KPCC Signage — export EVERYTHING (source project + installed data) into one archive, e.g. to copy to a laptop.
#   bash scripts/export-all.sh [output-dir]       (default: <project>/exports)
# Contents:
#   project/            the source folder (code, docs, scripts, banners, install/update scripts)
#   install/config/     kpcc.json (port, allowed networks, player token)  — keep the archive private
#   install/database/   kpcc.db — consistent snapshot taken with SQLite's backup API while KPCC keeps running
#   install/media/      all images, videos and audio
#   install/playlists/  readable JSON copy of every playlist
#   install/backups/    the automatic daily backups
#   install/logs/       recent logs
# Not included (regenerated automatically): thumbnails/, cache/, old app.pre-* code copies.
# Restore on a fresh Ubuntu PC: extract, run `sudo bash project/install.sh`, stop KPCC
# (`kpcc-signage stop`), copy install/* over /opt/kpcc-signage/, then `kpcc-signage start`.
set -euo pipefail
PROJECT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BASE="${KPCC_BASE:-/opt/kpcc-signage}"
OUT="${1:-$PROJECT/exports}"
mkdir -p "$OUT"
STAMP=$(date +%Y%m%d-%H%M)
NAME="kpcc-signage-full-$STAMP"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

mkdir -p "$TMP/$NAME/install/database"
python3 - "$BASE/database/kpcc.db" "$TMP/$NAME/install/database/kpcc.db" <<'PY'
import sqlite3, sys
src = sqlite3.connect(f"file:{sys.argv[1]}?mode=ro", uri=True)
dst = sqlite3.connect(sys.argv[2])
src.backup(dst)
ok = dst.execute("PRAGMA integrity_check").fetchone()[0]
print("database snapshot:", ok, "| schema", dst.execute("PRAGMA user_version").fetchone()[0],
      "| media", dst.execute("SELECT COUNT(*) FROM media").fetchone()[0],
      "| playlists", dst.execute("SELECT COUNT(*) FROM playlists").fetchone()[0])
dst.close()
if ok != "ok":
    sys.exit("database snapshot failed integrity check")
PY
ln -s "$PROJECT" "$TMP/$NAME/project"
for d in config media playlists backups logs; do
  [[ -e "$BASE/$d" ]] && ln -s "$BASE/$d" "$TMP/$NAME/install/$d"
done
cat > "$TMP/$NAME/README.txt" <<EOF
KPCC Signage full export, $(date '+%d %b %Y %H:%M') from $(hostname)
project/  = source folder          install/ = contents of $BASE (database is a consistent snapshot)
Restore: sudo bash project/install.sh ; kpcc-signage stop ; sudo cp -a install/. $BASE/ ; sudo chown -R $(id -un): $BASE ; kpcc-signage start
The archive contains the player token and password hashes: keep it private.
EOF

# media is already compressed (JPG/MP4/MP3), so fast gzip is enough
tar -C "$TMP" -chf - --exclude="$NAME/project/exports" --exclude='__pycache__' "$NAME" | gzip -1 > "$OUT/$NAME.tar.gz"
( cd "$OUT" && sha256sum "$NAME.tar.gz" > "$NAME.tar.gz.sha256" )
echo "wrote $OUT/$NAME.tar.gz ($(du -h "$OUT/$NAME.tar.gz" | cut -f1))"
