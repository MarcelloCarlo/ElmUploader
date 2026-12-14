#!/bin/bash
# build.sh — build ElmUploader.jad / ElmUploader.jar for the Sony
# Ericsson Elm (J10i2).
#
# Thin wrapper: the pipeline itself is cross-platform and lives in
# build.py (also used by build.ps1 on Windows). It runs on macOS,
# Linux, and Git Bash on Windows.
#
# Requirements: a JDK 11+ (JAVA_HOME or PATH — see build.py's lookup
# order) and Python 3. ProGuard and ECJ are fetched automatically into
# tools/ on first build.
#
# Usage:  ./build.sh [port] [nfs-host] [nfs-export]
#   port       — port serve.py listens on (default 8080)
#   nfs-host   — optional: NFS server IP to bake into the JAD as default
#   nfs-export — optional: export path to bake in (e.g. /volume1/photo)

set -euo pipefail
cd "$(dirname "$0")"

PY=""
for c in python3 python; do
  if command -v "$c" >/dev/null 2>&1 && "$c" -c "" >/dev/null 2>&1; then
    PY="$c"; break
  fi
done
if [ -z "$PY" ]; then
  echo "error: python3 not found" >&2
  exit 1
fi

exec "$PY" build.py "$@"

