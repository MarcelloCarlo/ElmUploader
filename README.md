# ElmUploader — NFS photo uploader for the Sony Ericsson Elm (J10i2)

A Java ME (MIDP 2.0 / CLDC 1.1) app that uploads photos from the phone's
microSD card to an NFS v3 server over WiFi — using the same wire protocol
and on-server layout as the **albumX10** app (Xperia X10 Mini), so both
phones can feed the same server:

```
/<export>/YYYY/MM/DD/filename.jpg
```

- **NFS v3 client in the phone**: ONC/RPC v2 over TCP (GCF `SocketConnection`),
  MOUNT protocol, AUTH_SYS credentials — ported from albumX10's `net/nfs`
  package.
- **Configurable AUTH_SYS credentials (uid/gid + auth name)**: NFS v3 has
  no username/password authentication — the numeric uid/gid in the AUTH_SYS
  header are the credential, and they're editable in Settings. Defaults to
  nobody/nogroup (65534), same as albumX10. Set them to your uid/gid if the
  server maps ownership by id (`id -u` / `id -g` on the Mac).
- **Thumbnail grid UI**: a custom Canvas grid (like albumX10's gallery) —
  3 columns, EXIF-embedded thumbnails, green dot = already on the server,
  blue bar = marked for upload. Joystick moves focus, OK/FIRE marks a
  file, `*`/`#` page up/down. Sorted newest-first by **EXIF capture date**
  (DateTimeOriginal), falling back to file mtime — so copied files still
  land in the right order.
- **Debug mode**: Settings → Debug mode runs an HTTP server inside the
  MIDlet (default port 8081) with a status page (version, config, heap,
  counts, log) and a live tail:
  `curl http://<phone-ip>:8081/` and `curl -N http://<phone-ip>:8081/tail`.
  Every scan, RPC connect, watchdog timeout, mount and per-file upload
  event is logged. Say yes when the phone asks about incoming
  connections.
- **Auto upload**: uploads everything unsent on app start (toggle), and
  `PushRegistry.registerAlarm` relaunches the app on a timer (interval in
  hours) — the J2ME answer to albumX10's AutoUploadService. The phone may
  ask once for permission to start the app automatically.
- **Minimized uploads**: no separate upload screen — progress runs in
  the header (`uploading 3/12: DSC07666.JPG`), a Stop command appears on
  the grid only while a transfer is active, and the grid stays browsable
  throughout. Manual uploads end with a summary popup; auto-syncs stay
  silent unless something fails.
- **Auto rescan**: a background poller re-lists the card every 30s
  (directory listings only — cheap) and triggers a full rescan when the
  image count changes. Capture a photo with the app active or minimized
  and it appears in the grid (and syncs, with auto upload on) within
  about a minute. The EXIF-date cache makes those rescans incremental —
  only new files are re-read. Disabled automatically if a scan hits the
  memory limit.
- **No fixed file cap**: the scan is bounded by the KVM's 3MB heap, not a
  number — it stops gracefully (and logs it) when free memory runs low,
  so a 32GB card loads as many photos as the heap allows. Per-file
  memory was trimmed (names are derived from paths, markers are stored
  in chunked RMS records) and the sort is a quicksort, since insertion
  sort stalls at thousands of files.
- **Date folders** from the file's last-modified time (the camera sets it
  to the capture time). albumX10 prefers EXIF; J2ME has no EXIF reader, so
  mtime is the source.
- **Duplicate detection**: skips a file if the server already has the same
  name with the same size — same rule as albumX10.
- **Sent markers**: `name|size` entries in an RMS record store (the J2ME
  equivalent of albumX10's `.upl` markers), shown as the green dot.
- **HTTP fallback**: can also POST to `serve.py` (no date layout in that
  mode).
- **Auto versioning**: `build.sh` stamps MIDlet-Version from `midlet/VERSION`
  and bumps it after each successful build — every rebuild is a valid OTA
  update (phones refuse an update whose version isn't higher).

## Layout

```
uploader/
├── serve.py              companion server: hosts the JAD/JAR for WiFi install
│                         + receives HTTP-mode uploads into ./uploads/
│                         (cross-platform: macOS, Linux, Windows)
├── uploads/              HTTP-mode upload destination
├── midlet/
│   ├── src/              the app (one package-less class per file)
│   │   ├── ElmUploader.java   UI: grid + settings + status, alarm chain
│   │   ├── ThumbGrid.java     Canvas thumbnail grid (the gallery)
│   │   ├── ThumbLoader.java   background thumbnail extraction
│   │   ├── ExifThumb.java     EXIF thumbnail extraction from JPEG APP1
│   │   ├── Worker.java        scan / NFS upload / HTTP upload / test
│   │   ├── ServerCfg.java     server config (uid/gid/auto) + RMS
│   │   ├── OncRpcClient.java  ONC/RPC v2 over TCP, AUTH_SYS, rpcbind
│   │   ├── MountClient.java   MOUNT protocol v3
│   │   ├── NfsClient.java     NFS v3: LOOKUP/MKDIR/CREATE/WRITE/COMMIT…
│   │   ├── XdrBuffer.java     XDR encode/decode
│   │   └── LongList.java      growable long[] (no autoboxing on CLDC)
│   ├── gen_stubs.py       compile-only MIDP/CLDC/JSR-75 API stubs
│   ├── build.py           the build pipeline (cross-platform core)
│   ├── build.sh           wrapper for macOS / Linux / Git Bash
│   ├── build.ps1          wrapper for Windows PowerShell
│   ├── VERSION            last-built version; bumped automatically
│   ├── tools/             cached ECJ + ProGuard jars (auto-downloaded)
│   └── bin/               ElmUploader.jad + ElmUploader.jar (built)
└── test/
    ├── shim/              desktop Connector/SocketConnection + RMS shim
    ├── TestNfs.java       runs the real client against a real server
    └── run-test.sh        ./run-test.sh <host> <export> [file]
```

## Building

Requirements (once): a JDK 11+ (e.g. [Temurin](https://adoptium.net)) and
Python 3. ECJ and ProGuard are downloaded automatically into
`midlet/tools/` on first build — no package manager needed.

```bash
cd midlet
./build.sh                    # builds bin/ElmUploader.jad + .jar
./build.sh 8080 192.168.1.20 /volume1/photo   # bake in defaults: serve
                              # port, NFS host, export path
```

On Windows, either works too:

```powershell
cd midlet
.\build.ps1                   # same args as build.sh
# or, under Git Bash: ./build.sh
```

The pipeline lives in `build.py` (cross-platform); `build.sh` and
`build.ps1` are thin wrappers around it. JDK lookup order:
`JAVA_HOME`, `~/.jdks/*` (Windows/IntelliJ-style installs), Homebrew
paths, then `PATH`.

Why the toolchain looks odd:

- **No MIDP SDK for modern machines**, so `gen_stubs.py` generates a
  compile-only stub jar of exactly the API surface used (the phone has
  the real classes at runtime).
- **String concat must compile to `StringBuffer`** — the KVM has no
  `StringBuilder` — and generics/autoboxing must be rejected at compile
  time. That's ECJ (Eclipse batch compiler) at `-1.4` compliance, not
  `javac` (which cannot emit CLDC-compatible concat). The build checks
  the bytecode for stray `StringBuilder` references and fails if found.
- **CLDC preverification** (StackMap attributes) is done by ProGuard's
  `-microedition` mode. Output class files are version 46.0.

## Installing on the phone (no USB cable needed)

`serve.py` is the installer — the Elm's browser performs MIDlet OTA
installs over HTTP:

```bash
cd uploader
python3 serve.py 8080        # or: python serve.py 8080 (Windows)
```

On the phone:
1. Connect the Elm to your WiFi (Settings → Connectivity → Wi-Fi).
2. Open the web browser, go to `http://<machine-ip>:8080/ElmUploader.jad`
   (`serve.py` prints the URL; the machine and phone must be on the same
   network, and the OS firewall may ask to allow incoming connections
   once).
3. The browser downloads the JAD, fetches the JAR, and prompts to install.
4. Start it from **Menu → Organiser → Applications** (or Games).

Note: install downloads come from the machine running `serve.py`; photo
uploads go straight to the NFS server. Nothing needs the USB cable.

## Configuring the server on the phone

Open the app → **Settings**:
- Protocol: **NFS (albumX10 layout)**
- NFS host: the address of the machine running nfsd (the one albumX10
  uploads to)
- Export path: e.g. `/volume1/photo` — exactly the path albumX10 uses
- UID / GID: the AUTH_SYS credential to present. Default 65534
  (nobody/nogroup, albumX10's value). Set to your account's uid/gid
  if the server assigns ownership by id — on the Mac `id -u` / `id -g`.
- Auth name: the "machine name" in the credential (informational; some
  servers log it).
- Auto upload → "Upload automatically on start", and a wake interval in
  hours (0 = no alarm). With an interval set, the phone launches the app
  by itself every N hours and syncs — say yes when the phone asks for
  automatic-start permission (once).

**Save**, then **Test connection** — it mounts the export and reports
back. If that passes, **Upload** works.

If your NFS server requires non-default ports, the client resolves them
via rpcbind (port 111) first and falls back to the standard 20048/2049.

If you ever stand up the export on a Mac instead: nfsd needs `-mapall`
(or equivalent) if the client presents an unmapped uid.

## Using it

1. Set the camera to **save photos to the memory card** (JSR-75 can't
   see phone-internal storage).
2. Snap photos, open ElmUploader — the grid shows the newest photos
   first with thumbnails from the EXIF previews. Mark files with OK/FIRE
   or press **Upload** straight away (everything unsent goes).
3. Files land in `<export>/YYYY/MM/DD/` on the server; uploaded files
   get the green dot and won't re-upload. **Clear sent list** in
   Settings re-queues everything.
4. With auto upload + an interval configured, you don't open the app at
   all — the phone wakes itself, syncs, and re-arms.

Note: photos edited/re-saved on other devices often lose their EXIF
thumbnail — those cells show a placeholder box instead of a preview.
The photo still uploads fine.

## Permissions / prompts (unsigned MIDlet)

The first file read and each connection may prompt:
- "Allow application to read user data?" — set to *Always allowed* /
  *Yes, this session* if the phone offers it (Settings → Java →
  permissions).
- Network access may ask which data account to use — **pick WiFi** so
  you don't burn 2G data.

## Verifying before the phone does it

The `test/` harness compiles the *same* client sources against a
`java.net.Socket` shim and runs the full flow against your real server:

```bash
cd test
./run-test.sh 192.168.1.20 /volume1/photo ~/Pictures/test.jpg
```

It mounts, creates today's date folders, uploads, and verifies the
size the server reports. Run this first whenever you change the client
code — debugging wire bugs over a T9 keypad is no fun.

## Stabilization (v1.0.18)

Every known KVM misbehavior of this phone has a defined, graceful answer:

- **UI marshaling**: every worker→UI hop goes through `runUi`, which
  wraps the event-thread runnable so a KVM `Error` inside is logged
  (`ui: ...`) instead of crashing the event loop.
- **Worker fatals**: `workerDied` saves the sent markers the batch
  earned, refreshes the grid, clears the header, and reports over the
  grid — `busy` can never wedge and progress is never lost.
- **Alarm support detection**: this firmware throws bare `Error`s from
  `PushRegistry.registerAlarm`; after the first failure the app never
  calls it again (no AMS churn, no log spam). Alarms only ever cancel
  registrations the app itself made.
- **Cheap resume**: returning to the app pokes the watcher for a
  directory-count check instead of running a full rescan; the full scan
  happens only when the count actually changed.
- **Guarded everything**: thread start, Canvas `keyPressed`, all
  close/finally paths, and the per-file EXIF loop (with a 2s retry for
  just-captured files) catch `Throwable`, log, and keep going.
- **EXIF cache**: bounded Hashtable (1500 entries, O(1) lookups) —
  heap-flat and fast at any library size.
- **Content reads are serialized**: the thumbnail loader pauses while
  any worker is busy (two concurrent file reads crash this KVM's
  permission system).

## Differences from albumX10

- No username/password: NFS v3 doesn't have them — the editable
  uid/gid in AUTH_SYS is the credential (albumX10's username/password
  fields only mattered for its SMB mode).
- No EXIF date parsing for folders (folders use file mtime) — but the
  EXIF *thumbnail* and *date* are parsed for the grid's previews and
  sort order.
- No SMB; auto upload runs via PushRegistry alarms instead of a
  background service (MIDlets have no such thing).
- 16 KB write chunks instead of 32 KB (KVM heap headroom).
- One server config instead of a server list.
- No TLS: NFS on your LAN, like albumX10's NFS mode.
