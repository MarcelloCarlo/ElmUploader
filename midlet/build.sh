#!/bin/bash
# build.sh — build ElmUploader.jad / ElmUploader.jar for the Sony Ericsson Elm (J10i2)
#
# Toolchain, all macOS-native:
#   1. stubs/midp-stubs.jar  — compile-only MIDP/CLDC/JSR-75 API stubs (gen_stubs.py)
#   2. ECJ (Eclipse compiler) at -1.4 compliance:
#        String concatenation -> StringBuffer (the KVM has no StringBuilder),
#        and 1.4 language level forbids generics/autoboxing/enhanced-for
#   3. ProGuard -microedition — CLDC preverification (StackMap attributes)
#   4. jar + jad, with this Mac's LAN IP baked in as Uploader-URL
#
# Requirements: brew install openjdk proguard   (plus curl + python3)
#
# Usage:  ./build.sh [port] [nfs-host] [nfs-export]
#   port      — port serve.py listens on (default 8080)
#   nfs-host  — optional: NFS server IP to bake into the JAD as default
#   nfs-export— optional: export path to bake in (e.g. /volume1/photo)

set -euo pipefail
cd "$(dirname "$0")"

PORT="${1:-8080}"
NFS_HOST="${2:-}"
NFS_EXPORT="${3:-}"

# ---- version handling ------------------------------------------------
# The phone only accepts an OTA update when MIDlet-Version is HIGHER than
# the installed one, so the version in VERSION is stamped into the build
# and then bumped for the next one. VERSION always names the build that
# currently sits in bin/.
VERSION_FILE="VERSION"
if [ -f "$VERSION_FILE" ]; then
  VERSION="$(cat "$VERSION_FILE")"
else
  VERSION="1.0.0"
fi
TOOLS=tools
mkdir -p "$TOOLS" build/classes bin

# ---------------------------------------------------------------- JDK
# Prefer Homebrew's real javac — /usr/bin/javac is a stub that errors
# without a system JVM installed.
JAVAC=""
for c in /opt/homebrew/opt/openjdk/bin/javac \
         /usr/local/opt/openjdk/bin/javac; do
  if [ -x "$c" ]; then JAVAC="$c"; break; fi
done
if [ -z "$JAVAC" ]; then
  JAVAC="$(command -v javac || true)"
fi
if [ -z "$JAVAC" ]; then
  echo "error: no javac found — run: brew install openjdk" >&2
  exit 1
fi
JBIN="$(cd "$(dirname "$JAVAC")" && pwd)"
JAVA="$JBIN/java"
JAR="$JBIN/jar"
JHOME="$(dirname "$JBIN")"
# Homebrew's openjdk formula nests the real JDK home under libexec
JMOD=""
for c in "$JHOME/jmods/java.base.jmod" \
         "$JHOME/libexec/openjdk.jdk/Contents/Home/jmods/java.base.jmod"; do
  if [ -f "$c" ]; then JMOD="$c"; break; fi
done
echo ">> using JDK at $JHOME"

# ------------------------------------------------------------- stubs
if [ ! -f stubs/midp-stubs.jar ]; then
  echo ">> generating MIDP stubs"
  python3 gen_stubs.py stubs/src
  rm -rf stubs/classes && mkdir -p stubs/classes
  find stubs/src -name '*.java' -print0 | xargs -0 "$JAVAC" -nowarn -d stubs/classes
  "$JAR" cf stubs/midp-stubs.jar -C stubs/classes .
fi

# --------------------------------------------------------------- ECJ
# Newer ECJ releases dropped pre-1.5 compliance; 3.33.0 is the newest
# that still accepts -1.4 AND can read a current JDK's platform classes
# (older ones choke on Java 21+ class files). The jar is cached under tools/.
ECJ_VERSIONS="3.33.0"
compiled=0
for v in $ECJ_VERSIONS; do
  f="$TOOLS/ecj-$v.jar"
  if [ ! -f "$f" ]; then
    echo ">> downloading ECJ $v from Maven Central"
    curl -fsSL -o "$f.tmp" "https://repo1.maven.org/maven2/org/eclipse/jdt/ecj/$v/ecj-$v.jar" \
      || { rm -f "$f.tmp"; echo "   (download failed, trying next)"; continue; }
    mv "$f.tmp" "$f"
  fi
  echo ">> compiling with ECJ $v at -1.4"
  rm -rf build/classes && mkdir -p build/classes
  if "$JAVA" -jar "$f" -1.4 -nowarn -encoding UTF-8 \
       -classpath stubs/midp-stubs.jar -d build/classes src/*.java; then
    compiled=1
    break
  fi
  echo "   (ECJ $v rejected -1.4 or the source; trying next version)"
done
if [ "$compiled" != 1 ]; then
  echo "error: no usable ECJ — see messages above" >&2
  exit 1
fi

# sanity check: no StringBuilder may appear in the bytecode
if "$JBIN/javap" -c -p build/classes/*.class | grep -q StringBuilder; then
  echo "error: bytecode references StringBuilder — KVM incompatible" >&2
  exit 1
fi
echo ">> bytecode clean (no StringBuilder references)"

# ----------------------------------------------------------- ProGuard
PROGUARD_JAR="$(command -v proguard >/dev/null 2>&1 && true || true)"
PGJ=""
for c in /opt/homebrew/Cellar/proguard/*/libexec/proguard.jar \
         /usr/local/Cellar/proguard/*/libexec/proguard.jar; do
  if [ -f "$c" ]; then PGJ="$c"; break; fi
done
if [ -z "$PGJ" ] && command -v proguard >/dev/null 2>&1; then
  PGJ="proguard"   # a wrapper on PATH; invoked without java -jar
fi
if [ -z "$PGJ" ]; then
  echo "error: ProGuard not found — run: brew install proguard" >&2
  exit 1
fi

# Java's own classes (Object, String, ...) need to be on the library
# path for preverification. With JDK 9+ they live in java.base.jmod.
if [ -n "$JMOD" ]; then
  LIBJARS="$JMOD(!**.japi;!module-info.class)"
else
  LIBJARS=""
fi

# NB: ProGuard resolves relative paths in the .pro file relative to the
# file's own directory — use absolute paths.
cat > build/proguard.pro <<EOF
-injars "$PWD/build/classes"
-outjars "$PWD/build/preverified.jar"
-libraryjars "$PWD/stubs/midp-stubs.jar"
-keep public class ElmUploader extends javax.microedition.midlet.MIDlet
-microedition
-dontobfuscate
-dontoptimize
-dontwarn
EOF

if [ -n "$LIBJARS" ]; then
  printf '%s\n' "-libraryjars $LIBJARS" >> build/proguard.pro
fi

echo ">> preverifying (CLDC StackMap) with ProGuard"
rm -f build/preverified.jar
if [ "$PGJ" = "proguard" ]; then
  proguard -include build/proguard.pro
else
  "$JAVA" -jar "$PGJ" -include build/proguard.pro
fi

# ------------------------------------------------------- jar + jad
IP="$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || echo 127.0.0.1)"
URL="http://${IP}:${PORT}/upload"

rm -rf build/pkg && mkdir -p build/pkg
(cd build/pkg && "$JAR" xf ../../build/preverified.jar)

cat > build/MANIFEST.MF <<EOF
Manifest-Version: 1.0
MIDlet-Name: Elm Uploader
MIDlet-Version: $VERSION
MIDlet-Vendor: j10i
MIDlet-1: ElmUploader,,ElmUploader
MicroEdition-Profile: MIDP-2.0
MicroEdition-Configuration: CLDC-1.1
Uploader-Type: nfs
Uploader-Host: $NFS_HOST
Uploader-Export: $NFS_EXPORT
Uploader-URL: $URL
EOF

rm -f bin/ElmUploader.jar
"$JAR" cfm bin/ElmUploader.jar build/MANIFEST.MF -C build/pkg .

SIZE="$(stat -f%z bin/ElmUploader.jar)"
cat > bin/ElmUploader.jad <<EOF
MIDlet-Name: Elm Uploader
MIDlet-Version: $VERSION
MIDlet-Vendor: j10i
MIDlet-1: ElmUploader,,ElmUploader
MicroEdition-Profile: MIDP-2.0
MicroEdition-Configuration: CLDC-1.1
MIDlet-Jar-URL: ElmUploader.jar
MIDlet-Jar-Size: $SIZE
Uploader-Type: nfs
Uploader-Host: $NFS_HOST
Uploader-Export: $NFS_EXPORT
Uploader-URL: $URL
EOF

# bump the patch version for the NEXT build so every rebuild is a
# valid OTA update on the phone
V1="${VERSION%%.*}"
VREST="${VERSION#*.}"
V2="${VREST%%.*}"
V3="${VREST#*.}"
printf '%s.%s.%s\n' "$V1" "$V2" "$((V3 + 1))" > "$VERSION_FILE"

echo ""
echo ">> done: bin/ElmUploader.jad v$VERSION ($SIZE-byte jar)"
echo ">> phone install URL: http://${IP}:${PORT}/ElmUploader.jad"
echo ">> (start serve.py first: python3 ../serve.py $PORT)"
echo ">> next build will be v$(cat "$VERSION_FILE")"
