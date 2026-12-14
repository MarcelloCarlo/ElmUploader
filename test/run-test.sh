#!/bin/bash
# run-test.sh — compile the MIDlet NFS client + desktop shim and run the
# end-to-end test against a real NFS server.
#
#   ./run-test.sh <host> <export-path> [local-file]
#
# Example:
#   ./run-test.sh 192.168.1.20 /volume1/photo ~/Pictures/IMG_0001.jpg

set -euo pipefail
cd "$(dirname "$0")"

JAVAC=""
for c in /opt/homebrew/opt/openjdk/bin/javac /usr/local/opt/openjdk/bin/javac; do
  if [ -x "$c" ]; then JAVAC="$c"; break; fi
done
[ -z "$JAVAC" ] && JAVAC="$(command -v javac || true)"
if [ -z "$JAVAC" ]; then
  echo "error: no javac — brew install openjdk" >&2
  exit 1
fi

JAVA="$(dirname "$JAVAC")/java"

rm -rf classes && mkdir -p classes
"$JAVAC" -d classes \
  shim/javax/microedition/io/*.java \
  shim/javax/microedition/rms/*.java \
  ../midlet/src/XdrBuffer.java \
  ../midlet/src/Log.java \
  ../midlet/src/OncRpcClient.java \
  ../midlet/src/MountClient.java \
  ../midlet/src/NfsClient.java \
  ../midlet/src/ServerCfg.java \
  TestNfs.java

exec "$JAVA" -cp classes TestNfs "$@"
