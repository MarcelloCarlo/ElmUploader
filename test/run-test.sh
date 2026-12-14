#!/bin/bash
# run-test.sh — compile the MIDlet NFS client + desktop shim and run the
# end-to-end test against a real NFS server.
#
#   ./run-test.sh <host> <export-path> [local-file]
#
# Example:
#   ./run-test.sh 192.168.1.20 /volume1/photo ~/Pictures/IMG_0001.jpg
#
# Works on macOS, Linux, and Git Bash on Windows (JDK lookup order:
# JAVA_HOME, ~/.jdks, Homebrew, PATH).

set -euo pipefail
cd "$(dirname "$0")"

JAVAC=""
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JAVAC="$JAVA_HOME/bin/javac"
fi
if [ -z "$JAVAC" ]; then
  for c in "$HOME"/.jdks/*/bin/javac \
           /opt/homebrew/opt/openjdk/bin/javac \
           /usr/local/opt/openjdk/bin/javac; do
    if [ -x "$c" ]; then JAVAC="$c"; break; fi
  done
fi
if [ -z "$JAVAC" ]; then
  JAVAC="$(command -v javac || true)"
fi
if [ -z "$JAVAC" ]; then
  echo "error: no javac — install a JDK (e.g. Temurin 21) and set JAVA_HOME" >&2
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
