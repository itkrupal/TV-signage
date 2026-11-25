#!/usr/bin/env bash
# Create a KPCC Signage backup (database + configuration + playlist exports).
# Optional: --with-media DEST  also copies the media folder to DEST (e.g. a USB drive).
set -euo pipefail
kpcc-signage backup create
if [[ "${1:-}" == "--with-media" && -n "${2:-}" ]]; then
  MEDIA=$(python3 -c "import json;print(json.load(open('/opt/kpcc-signage/config/kpcc.json')).get('media_root') or '/opt/kpcc-signage/media')")
  DEST="$2/kpcc-media-$(date +%Y%m%d)"
  mkdir -p "$DEST" && cp -a --no-preserve=ownership "$MEDIA/." "$DEST/"
  cp -a /opt/kpcc-signage/backups/"$(ls -t /opt/kpcc-signage/backups | grep '^kpcc-backup' | head -1)" "$2/"
  echo "Media copied to $DEST"
fi
