#!/usr/bin/env python3
"""
build.py — cross-platform build for ElmUploader.jad / ElmUploader.jar
(Sony Ericsson Elm, J10i2).

This is the single source of truth for the pipeline; build.sh (macOS,
Linux, Git Bash) and build.ps1 (Windows PowerShell) are thin wrappers
around it. The original macOS-only build.sh logic lives on here:

  1. stubs/midp-stubs.jar — compile-only MIDP/CLDC/JSR-75 API stubs
     (gen_stubs.py), so a modern JDK can type-check the MIDlet source
  2. ECJ (Eclipse compiler) at -1.4 compliance:
        String concatenation -> StringBuffer (the KVM has no
        StringBuilder), and 1.4 language level forbids generics /
        autoboxing / enhanced-for
  3. ProGuard -microedition — CLDC preverification (StackMap
     attributes); output class files are version 46.0
  4. jar + jad, with this machine's LAN IP baked in as Uploader-URL

Requirements:
  - a JDK 11+ (javac/java/jar) on PATH or at JAVA_HOME
  - Python 3.6+ (this script)
  - ProGuard: midlet/tools/proguard-base-*.jar (auto-downloaded from
    Maven Central on first build), or 'proguard' on PATH

Usage:  python build.py [port] [nfs-host] [nfs-export]
  port       — port serve.py listens on (default 8080)
  nfs-host   — optional: NFS server IP to bake into the JAD as default
  nfs-export — optional: export path to bake in (e.g. /volume1/photo)
"""

import os
import re
import shutil
import socket
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
TOOLS = os.path.join(HERE, "tools")

PORT = sys.argv[1] if len(sys.argv) > 1 else "8080"
NFS_HOST = sys.argv[2] if len(sys.argv) > 2 else ""
NFS_EXPORT = sys.argv[3] if len(sys.argv) > 3 else ""

# ECJ releases that still accept -1.4 compliance AND can read a current
# JDK's platform classes. Cached under tools/ on first use.
ECJ_VERSIONS = ["3.33.0", "3.21.0", "3.14.0"]
ECJ_URL = ("https://repo1.maven.org/maven2/org/eclipse/jdt/ecj/"
           "%s/ecj-%s.jar")
PROGUARD_VERSION = "7.6.1"
PROGUARD_URL = ("https://github.com/Guardsquare/proguard/releases/"
                "download/v%s/proguard-%s.zip")


def die(msg):
    sys.stderr.write("error: %s\n" % msg)
    sys.exit(1)


def run(cmd, **kw):
    print("   $ " + " ".join(cmd))
    return subprocess.run(cmd, **kw)


# ------------------------------------------------------------- JDK
def find_jdk():
    """Locate javac/java/jar; return (javac, java, jar, jhome)."""
    env = os.environ.get("JAVA_HOME", "")
    candidates = []
    if env:
        candidates.append(os.path.join(env, "bin"))
    # Windows: IntelliJ-style per-user JDK installs
    user_jdks = os.path.join(os.path.expanduser("~"), ".jdks")
    if os.path.isdir(user_jdks):
        for name in sorted(os.listdir(user_jdks), reverse=True):
            candidates.append(os.path.join(user_jdks, name, "bin"))
    # macOS Homebrew
    candidates += [
        "/opt/homebrew/opt/openjdk/bin",
        "/usr/local/opt/openjdk/bin",
    ]
    candidates.append(os.path.dirname(shutil.which("javac") or ""))

    exe = ".exe" if os.name == "nt" else ""
    for c in candidates:
        javac = os.path.join(c, "javac" + exe)
        if os.path.isfile(javac):
            jbin = os.path.abspath(c)
            return (javac,
                    os.path.join(jbin, "java" + exe),
                    os.path.join(jbin, "jar" + exe),
                    os.path.dirname(jbin))
    die("no javac found — install a JDK (e.g. Temurin 21) and set "
        "JAVA_HOME, or put it on PATH")


def jmod_path(jhome):
    """Java's own classes (Object, String, ...) for ProGuard's library
    path. With JDK 9+ they live in java.base.jmod; Homebrew nests the
    real JDK home under libexec."""
    for c in (
        os.path.join(jhome, "jmods", "java.base.jmod"),
        os.path.join(jhome, "libexec", "openjdk.jdk", "Contents",
                     "Home", "jmods", "java.base.jmod"),
    ):
        if os.path.isfile(c):
            return c
    return None


def extract_java_base(jmod):
    """ProGuard (7.6.x) can't read .jmod archives — unpack the classes
    into a plain directory once and use that as -libraryjars."""
    out = os.path.join(HERE, "build", "java-base-classes")
    if os.path.isdir(out) and os.listdir(out):
        return out
    import zipfile
    print(">> extracting java.base classes from the JDK (one-time)")
    shutil.rmtree(out, ignore_errors=True)
    os.makedirs(out)
    with zipfile.ZipFile(jmod) as z:
        for name in z.namelist():
            if not name.startswith("classes/") or not name.endswith(".class"):
                continue
            if name.endswith("module-info.class"):
                continue
            rel = name[len("classes/"):]
            dest = os.path.join(out, rel)
            os.makedirs(os.path.dirname(dest), exist_ok=True)
            with z.open(name) as src, open(dest, "wb") as dst:
                shutil.copyfileobj(src, dst)
    return out


# ------------------------------------------------------------- LAN IP
def lan_ip():
    """This machine's LAN address, baked into the JAD as Uploader-URL.
    UDP connect() picks the route without sending packets."""
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            s.connect(("10.255.255.255", 1))
            return s.getsockname()[0]
        finally:
            s.close()
    except OSError:
        return "127.0.0.1"


# ------------------------------------------------------------- download
def fetch(url, dest):
    print(">> downloading %s" % url)
    tmp = dest + ".tmp"
    if os.name == "nt":
        # curl.exe ships with Windows 10 1803+; avoids firewall
        # prompts that Invoke-WebRequest can trigger
        r = run(["curl", "-fsSL", "-o", tmp, url])
        ok = r.returncode == 0
    else:
        r = run(["curl", "-fsSL", "-o", tmp, url])
        ok = r.returncode == 0
    if not ok:
        if os.path.exists(tmp):
            os.remove(tmp)
        return False
    os.replace(tmp, dest)
    return True


def ensure_ecj():
    for v in ECJ_VERSIONS:
        f = os.path.join(TOOLS, "ecj-%s.jar" % v)
        if not os.path.isfile(f):
            if not fetch(ECJ_URL % (v, v), f):
                print("   (download failed, trying next version)")
                continue
        return f, v
    die("no usable ECJ — see messages above")


def ensure_proguard():
    """The official release zip carries a self-contained lib/proguard.jar
    (Maven's proguard-base alone is missing its proguard-core deps)."""
    f = os.path.join(TOOLS, "proguard-%s.jar" % PROGUARD_VERSION)
    if os.path.isfile(f):
        return f
    import zipfile
    print(">> downloading ProGuard %s" % (PROGUARD_URL %
                                          (PROGUARD_VERSION, PROGUARD_VERSION)))
    tmp = os.path.join(TOOLS, "proguard-%s.zip" % PROGUARD_VERSION)
    if not fetch(PROGUARD_URL % (PROGUARD_VERSION, PROGUARD_VERSION), tmp):
        die("could not download ProGuard — see messages above")
    with zipfile.ZipFile(tmp) as z:
        member = "proguard-%s/lib/proguard.jar" % PROGUARD_VERSION
        with z.open(member) as src, open(f, "wb") as dst:
            shutil.copyfileobj(src, dst)
    os.remove(tmp)
    return f


# ------------------------------------------------------------- version
def read_version():
    path = os.path.join(HERE, "VERSION")
    if os.path.isfile(path):
        with open(path) as f:
            return f.read().strip()
    return "1.0.0"


def bump_version(version):
    v1, rest = version.split(".", 1)
    v2, v3 = rest.split(".", 1)
    path = os.path.join(HERE, "VERSION")
    with open(path, "w") as f:
        f.write("%s.%s.%d\n" % (v1, v2, int(v3) + 1))


# ------------------------------------------------------------- pipeline
def build_stubs(javac, jar):
    stub_jar = os.path.join(HERE, "stubs", "midp-stubs.jar")
    if os.path.isfile(stub_jar):
        return
    print(">> generating MIDP stubs")
    src = os.path.join(HERE, "stubs", "src")
    run([sys.executable, os.path.join(HERE, "gen_stubs.py"), src])
    classes = os.path.join(HERE, "stubs", "classes")
    shutil.rmtree(classes, ignore_errors=True)
    os.makedirs(classes, exist_ok=True)
    sources = [os.path.join(base, f)
               for base, _, files in os.walk(src)
               for f in files if f.endswith(".java")]
    if run([javac, "-nowarn", "-d", classes] + sources).returncode != 0:
        die("stub compilation failed")
    if run([jar, "cf", stub_jar, "-C", classes, "."]).returncode != 0:
        die("could not jar the stubs")


def compile_midlet(java):
    ecj, ver = ensure_ecj()
    print(">> compiling with ECJ %s at -1.4" % ver)
    classes = os.path.join(HERE, "build", "classes")
    shutil.rmtree(classes, ignore_errors=True)
    os.makedirs(classes, exist_ok=True)
    sources = sorted(os.path.join(HERE, "src", f)
                     for f in os.listdir(os.path.join(HERE, "src"))
                     if f.endswith(".java"))
    r = run([java, "-jar", ecj, "-1.4", "-nowarn", "-encoding", "UTF-8",
             "-classpath", os.path.join(HERE, "stubs", "midp-stubs.jar"),
             "-d", classes] + sources)
    if r.returncode != 0:
        die("ECJ compilation failed")
    return classes


def check_no_stringbuilder(javap):
    """The KVM has no StringBuilder — ECJ -1.4 must emit StringBuffer."""
    print(">> checking bytecode for StringBuilder references")
    classes = os.path.join(HERE, "build", "classes")
    names = [os.path.splitext(f)[0]
             for f in os.listdir(classes) if f.endswith(".class")]
    out = run([javap, "-c", "-p", "-classpath", classes] + names,
              stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
              universal_newlines=True).stdout
    if "StringBuilder" in out:
        die("bytecode references StringBuilder — KVM incompatible")


def preverify(java, jhome):
    pgjar = ensure_proguard()
    print(">> preverifying (CLDC StackMap) with ProGuard")
    pro = os.path.join(HERE, "build", "proguard.pro")
    with open(pro, "w") as f:
        # NB: ProGuard resolves relative paths in the .pro file
        # relative to the file's own directory — use absolute paths.
        f.write("-injars \"%s\"\n" % os.path.join(HERE, "build", "classes"))
        f.write("-outjars \"%s\"\n" % os.path.join(HERE, "build",
                                                   "preverified.jar"))
        f.write("-libraryjars \"%s\"\n" % os.path.join(HERE, "stubs",
                                                       "midp-stubs.jar"))
        f.write("-keep public class ElmUploader extends "
                "javax.microedition.midlet.MIDlet\n")
        f.write("-microedition\n-dontobfuscate\n-dontoptimize\n-dontwarn\n")
        jmod = jmod_path(jhome)
        if jmod:
            f.write("-libraryjars \"%s\"\n" % extract_java_base(jmod))
    outjar = os.path.join(HERE, "build", "preverified.jar")
    if os.path.exists(outjar):
        os.remove(outjar)
    # The release jar has a Main-Class manifest entry, so -jar works.
    if run([java, "-jar", pgjar, "-include", pro]).returncode != 0:
        die("ProGuard preverification failed")
    return outjar


def package(jar, version):
    ip = lan_ip()
    url = "http://%s:%s/upload" % (ip, PORT)

    pkg = os.path.join(HERE, "build", "pkg")
    shutil.rmtree(pkg, ignore_errors=True)
    os.makedirs(pkg, exist_ok=True)
    if run([jar, "xf", os.path.join(HERE, "build", "preverified.jar")],
           cwd=pkg).returncode != 0:
        die("could not unpack preverified.jar")

    attrs = [
        ("MIDlet-Name", "Elm Uploader"),
        ("MIDlet-Version", version),
        ("MIDlet-Vendor", "j10i"),
        ("MIDlet-1", "ElmUploader,,ElmUploader"),
        ("MicroEdition-Profile", "MIDP-2.0"),
        ("MicroEdition-Configuration", "CLDC-1.1"),
        ("Uploader-Type", "nfs"),
        ("Uploader-Host", NFS_HOST),
        ("Uploader-Export", NFS_EXPORT),
        ("Uploader-URL", url),
    ]
    manifest = "Manifest-Version: 1.0\r\n"
    manifest += "".join("%s: %s\r\n" % kv for kv in attrs)

    mf = os.path.join(HERE, "build", "MANIFEST.MF")
    with open(mf, "wb") as f:
        f.write(manifest.encode("utf-8"))

    outjar = os.path.join(HERE, "bin", "ElmUploader.jar")
    os.makedirs(os.path.dirname(outjar), exist_ok=True)
    if os.path.exists(outjar):
        os.remove(outjar)
    if run([jar, "cfm", outjar, mf, "-C", pkg, "."]).returncode != 0:
        die("could not create ElmUploader.jar")

    size = os.path.getsize(outjar)
    jad = os.path.join(HERE, "bin", "ElmUploader.jad")
    with open(jad, "w", newline="") as f:
        f.write("MIDlet-Name: Elm Uploader\r\n")
        f.write("MIDlet-Version: %s\r\n" % version)
        f.write("MIDlet-Vendor: j10i\r\n")
        f.write("MIDlet-1: ElmUploader,,ElmUploader\r\n")
        f.write("MicroEdition-Profile: MIDP-2.0\r\n")
        f.write("MicroEdition-Configuration: CLDC-1.1\r\n")
        f.write("MIDlet-Jar-URL: ElmUploader.jar\r\n")
        f.write("MIDlet-Jar-Size: %d\r\n" % size)
        f.write("Uploader-Type: nfs\r\n")
        f.write("Uploader-Host: %s\r\n" % NFS_HOST)
        f.write("Uploader-Export: %s\r\n" % NFS_EXPORT)
        f.write("Uploader-URL: %s\r\n" % url)
    return size, ip


def main():
    os.makedirs(os.path.join(HERE, "build"), exist_ok=True)
    os.makedirs(os.path.join(HERE, "bin"), exist_ok=True)

    version = read_version()
    print(">> building ElmUploader v%s" % version)
    javac, java, jar, jhome = find_jdk()
    print(">> using JDK at %s" % jhome)

    build_stubs(javac, jar)
    compile_midlet(java)
    check_no_stringbuilder(os.path.join(os.path.dirname(javac), "javap"))
    preverify(java, jhome)
    size, ip = package(jar, version)

    # The phone only accepts an OTA update when MIDlet-Version is HIGHER
    # than the installed one — bump for the next build so every rebuild
    # is a valid OTA update.
    bump_version(version)

    print("")
    print(">> done: bin/ElmUploader.jad v%s (%d-byte jar)" % (version, size))
    print(">> phone install URL: http://%s:%s/ElmUploader.jad"
          % (ip, PORT))
    print(">> (start serve.py first: python ../serve.py %s)" % PORT)
    print(">> next build will be v%s" % read_version())


if __name__ == "__main__":
    main()
