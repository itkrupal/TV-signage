#!/usr/bin/env bash
# Restore a KPCC Signage backup.
#   bash restore.sh                 list backups
#   bash restore.sh NAME [--config] restore database (and kpcc.json with --config)
set -euo pipefail
if [[ -z "${1:-}" ]]; then kpcc-signage backup list; exit 0; fi
kpcc-signage stop || true
kpcc-signage backup restore "$@"
kpcc-signage start
echo "Restored $1 and restarted KPCC Signage."
