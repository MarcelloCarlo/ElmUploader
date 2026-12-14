import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Calendar;
import java.util.Hashtable;
import java.util.Date;
import java.util.Enumeration;
import java.util.Vector;

import javax.microedition.io.Connector;
import javax.microedition.io.HttpConnection;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;

/**
 * Background thread: card scan, NFS upload (albumX10-compatible layout),
 * HTTP upload fallback, and a connection test.
 */
public class Worker implements Runnable {

    static final int SCAN = 1;
    static final int UPLOAD = 2;      // manual: selection only
    static final int TEST = 3;
    static final int UPLOAD_ALL = 4;  // auto: everything unsent

    static final int NFS_CHUNK = 16384;   // smaller than albumX10's 32K — KVM heap
    static final int HTTP_CHUNK = 2048;
    static final int PROBE_LEN = 4096;    // EXIF date lives in the TIFF
                                         // header near the front; 4KB
                                         // covers it (was 16KB — the
                                         // extra I/O doubled scan time)
    static final int PROBE_LEN_MAX = 16384;  // fallback when the IFD
                                             // chain points deeper
    static final int SCAN_DEPTH = 6;
    // No fixed file cap any more: the scan is bounded by available heap
    // (KVM is 3MB) and stops gracefully when memory runs low. This is
    // just an absolute ceiling for array allocations.
    static final int SCAN_CAP = 20000;
    static final long MEM_SOFT = 256 * 1024;    // evict thumbnails below this
    static final long MEM_FLOOR = 128 * 1024;   // hard stop below this

    private ElmUploader app;
    private int mode;
    private byte[] probeBuf = new byte[PROBE_LEN_MAX];
    private boolean lowMemory = false;
    private int exifCount = 0;
    private int jpegs = 0;
    private int cacheHits = 0;

    /**
     * In-memory EXIF-date cache, keyed by "name|size" — only for files
     * whose capture date differs from their mtime (copied files). Lets a
     * rescan skip re-reading the first 16KB of every JPEG. Hashtable for
     * O(1) lookups, capped to bound the heap.
     */
    private static final int EXIF_CACHE_MAX = 1500;
    private static Hashtable exifCache = new Hashtable();

    Worker(ElmUploader app, int mode) {
        this.app = app;
        this.mode = mode;
    }

    public void run() {
        Log.add("worker: start mode " + String.valueOf(mode));
        try {
            if (mode == SCAN) {
                doScan();
            } else if (mode == UPLOAD) {
                doUpload();
            } else if (mode == TEST) {
                doTest();
            } else if (mode == UPLOAD_ALL) {
                doUploadAll();
            }
            Log.add("worker: done mode " + String.valueOf(mode));
        } catch (Throwable t) {
            // never let the worker die silently — workerDied saves the
            // markers it earned, restores the UI and reports over the grid
            Log.add("worker: FATAL mode " + String.valueOf(mode)
                    + " - " + Log.describe(t));
            try {
                app.workerDied(mode, Log.describe(t));
            } catch (Throwable ignored) {
                app.forceIdle();
            }
        }
    }

    // ------------------------------------------------------------------
    // Scanning
    // ------------------------------------------------------------------

    private void doScan() {
        // ---------------- phase 1: metadata pass (fast — no content reads)
        long t0 = System.currentTimeMillis();
        Vector paths = app.getPaths();
        LongList sizes = app.getSizes();
        LongList dates = app.getDates();
        paths.removeAllElements();
        sizes.clear();
        dates.clear();
        lowMemory = false;
        app.headerStatus("counting images...");

        Enumeration roots = FileSystemRegistry.listRoots();
        int rootCount = 0;
        while (roots.hasMoreElements()) {
            String root = (String) roots.nextElement();
            rootCount++;
            int before = paths.size();
            Log.add("scan: root " + root);
            scanDir("file:///" + root, 0, paths, sizes, dates);
            Log.add("scan: root " + root + " yielded "
                    + String.valueOf(paths.size() - before) + " files");
            if (lowMemory) {
                break;
            }
            if (paths.size() > SCAN_CAP) {
                Log.add("scan: safety cap hit at " + String.valueOf(SCAN_CAP)
                        + " files");
                break;
            }
        }
        int n = paths.size();
        Log.add("scan: sorting " + String.valueOf(n) + " files");
        sortNewestFirst(paths, sizes, dates);
        Log.add("scan: filling grid");
        fillGrid();
        app.gridReady();
        Log.add("scan: " + String.valueOf(n) + " files in "
                + String.valueOf(System.currentTimeMillis() - t0)
                + " ms (" + String.valueOf(rootCount) + " roots)");

        // ---------------- phase 2: EXIF dates, then re-sort
        // The grid is already usable (mtime order); this pass makes the
        // order and the upload folders use the true capture date.
        if (n > 0 && !app.isStopRequested()) {
            long t1 = System.currentTimeMillis();
            app.headerStatus("reading dates 0/" + String.valueOf(n));
            Log.add("scan: exif pass start");
            exifCount = 0;
            jpegs = 0;
            cacheHits = 0;
            for (int i = 0; i < n; i++) {
                if (app.isStopRequested()) {
                    Log.add("scan: EXIF pass interrupted");
                    break;
                }
                try {
                    exifOne(paths, sizes, dates, i);
                } catch (Throwable t) {
                    // After a capture-triggered rescan, file 0 is the
                    // just-photographed file, possibly still being written
                    // by the camera — wait and try that file once more.
                    Log.add("scan: exif loop error at file "
                            + String.valueOf(i) + " - " + Log.describe(t));
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException e) {
                        break;
                    }
                    try {
                        exifOne(paths, sizes, dates, i);
                        Log.add("scan: exif retry ok at file "
                                + String.valueOf(i));
                    } catch (Throwable t2) {
                        // systemic (e.g. app backgrounded and the AMS
                        // blocks content reads) — keep mtime dates
                        Log.add("scan: exif retry failed - ending pass, "
                                + "keeping mtime dates");
                        break;
                    }
                }
                if (jpegs % 100 == 0 && jpegs > 0) {
                    app.headerStatus("reading dates " + String.valueOf(jpegs)
                            + "/" + String.valueOf(n));
                    if (!checkMemory()) {
                        Log.add("scan: EXIF pass stopped early (low memory)");
                        break;
                    }
                }
            }
            Log.add("scan: EXIF pass over " + String.valueOf(jpegs)
                    + " JPEGs, " + String.valueOf(exifCount) + " dates ("
                    + String.valueOf(cacheHits) + " cached) in "
                    + String.valueOf(System.currentTimeMillis() - t1) + " ms");
            if (exifCount > 0) {
                sortNewestFirst(paths, sizes, dates);
                fillGrid();
            }
        }
        app.setWatchBaseline(n, lowMemory);
        app.headerStatus(null);
        app.scanFinished();
    }

    /** EXIF pass body for one file (index i) — used by the retry loop. */
    private void exifOne(Vector paths, LongList sizes, LongList dates, int i) {
        String p = (String) paths.elementAt(i);
        if (!isJpegName(p)) {
            return;
        }
        jpegs++;
        long mtime = dates.get(i);
        String name = p.substring(p.lastIndexOf('/') + 1);
        String key = name + "|" + String.valueOf(sizes.get(i));
        long cached = exifCacheGet(key);
        if (cached > 0) {
            dates.set(i, cached);
            exifCount++;
            cacheHits++;
            return;
        }
        long d = probeExifDate(p);
        if (d > 0) {
            dates.set(i, d);
            exifCount++;
            long diff = d - mtime;
            if (diff < 0) diff = -diff;
            if (diff > 120000L && exifCache.size() < EXIF_CACHE_MAX) {
                exifCache.put(key, new Long(d));
            }
        }
    }

    /** Cached EXIF date for "name|size", or -1. */
    private static long exifCacheGet(String key) {
        Long v = (Long) exifCache.get(key);
        if (v == null) {
            return -1;
        }
        return v.longValue();
    }

    private void fillGrid() {
        Vector paths = app.getPaths();
        LongList sizes = app.getSizes();
        ThumbGrid grid = app.getGrid();
        int n = paths.size();
        grid.setCount(n);
        for (int i = 0; i < n; i++) {
            String p = (String) paths.elementAt(i);
            String marker = p.substring(p.lastIndexOf('/') + 1)
                    + "|" + String.valueOf(sizes.get(i));
            grid.setFile(i, app.isMarkerSent(marker));
        }
        grid.dataReady();
    }

    /** Newest-first sort — quicksort on an index permutation, then a
     *  single permutation apply (the old version rebuilt three parallel
     *  collections per sort, which churned the 3MB KVM heap at 2k+
     *  files — and the scan sorts twice). */
    private static void sortNewestFirst(Vector paths, LongList sizes, LongList dates) {
        int n = paths.size();
        if (n < 2) return;
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        quicksort(order, dates, 0, n - 1);

        // permutation apply: one temp pass, then write back in place —
        // no Vector removal/rebuild (which was O(n) allocs + copies)
        Object[] sortedPaths = new Object[n];
        LongList sortedSizes = new LongList(n);
        LongList sortedDates = new LongList(n);
        for (int i = 0; i < n; i++) {
            sortedPaths[i] = paths.elementAt(order[i]);
            sortedSizes.add(sizes.get(order[i]));
            sortedDates.add(dates.get(order[i]));
        }
        for (int i = 0; i < n; i++) {
            paths.setElementAt(sortedPaths[i], i);
            sizes.set(i, sortedSizes.get(i));
            dates.set(i, sortedDates.get(i));
        }
    }

    private static void quicksort(int[] order, LongList dates, int lo, int hi) {
        if (lo >= hi) {
            return;
        }
        if (hi - lo < 10) {
            // small range: insertion sort
            for (int i = lo + 1; i <= hi; i++) {
                int j = i;
                while (j > lo && dates.get(order[j - 1]) < dates.get(order[j])) {
                    int t = order[j - 1];
                    order[j - 1] = order[j];
                    order[j] = t;
                    j--;
                }
            }
            return;
        }
        long pivot = dates.get(order[(lo + hi) / 2]);
        int i = lo;
        int j = hi;
        while (i <= j) {
            while (dates.get(order[i]) > pivot) i++;
            while (dates.get(order[j]) < pivot) j--;
            if (i <= j) {
                int t = order[i];
                order[i] = order[j];
                order[j] = t;
                i++;
                j--;
            }
        }
        if (lo < j) quicksort(order, dates, lo, j);
        if (i < hi) quicksort(order, dates, i, hi);
    }

    private void scanDir(String dirUrl, int depth, Vector paths,
                         LongList sizes, LongList dates) {
        if (depth > SCAN_DEPTH || app.isStopRequested()) {
            return;
        }
        FileConnection fc = null;
        try {
            fc = (FileConnection) Connector.open(dirUrl);
            if (!fc.exists() || !fc.isDirectory()) {
                return;
            }
            Enumeration entries = fc.list();
            while (entries.hasMoreElements()) {
                String name = (String) entries.nextElement();
                if (name.endsWith("/")) {
                    name = name.substring(0, name.length() - 1);
                }
                if (name.length() == 0 || name.charAt(0) == '.') {
                    continue;
                }
                String childUrl = dirUrl + name;
                if (isImageName(name)) {
                    long[] meta = stat(childUrl);
                    paths.addElement(childUrl);
                    sizes.add(meta[0]);
                    dates.add(meta[1]);
                    if (paths.size() % 100 == 0) {
                        app.headerStatus("counting images... "
                                + String.valueOf(paths.size()));
                        if (!checkMemory()) {
                            return;
                        }
                    }
                } else if (depth < SCAN_DEPTH) {
                    scanDir(childUrl + "/", depth + 1, paths, sizes, dates);
                }
                if (paths.size() > SCAN_CAP) {
                    return;
                }
            }
        } catch (SecurityException e) {
            Log.add("scan: denied " + dirUrl);
        } catch (IOException e) {
            Log.add("scan: io error " + dirUrl);
        } catch (Throwable t) {
            Log.add("scan: error " + dirUrl + " - " + Log.describe(t));
        } finally {
            if (fc != null) {
                try {
                    fc.close();
                } catch (Throwable t) {
                }
            }
        }
    }

    /**
     * Memory guard: the KVM heap (3MB) is the real scan limit on a 32GB
     * card full of photos. Forces a GC, then stops the scan gracefully
     * (with a log line) when free memory drops below the floor.
     */
    private boolean checkMemory() {
        if (lowMemory) {
            return false;
        }
        Runtime rt = Runtime.getRuntime();
        if (rt.freeMemory() < MEM_SOFT) {
            // thumbnails are droppable — evict and retry before giving up
            app.getGrid().evictThumbs();
            System.gc();
            if (rt.freeMemory() < MEM_FLOOR) {
                lowMemory = true;
                Log.add("scan: low memory, stopped at "
                        + String.valueOf(app.getPaths().size())
                        + " files (free " + String.valueOf(rt.freeMemory()) + ")");
                return false;
            }
        }
        return true;
    }

    private static boolean isImageName(String name) {
        String n = name.toLowerCase();
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png");
    }

    private static boolean isJpegName(String name) {
        String n = name.toLowerCase();
        return n.endsWith(".jpg") || n.endsWith(".jpeg");
    }

    /**
     * Cheap metadata read for the quick first pass: one open, no content
     * reads.
     *
     * @return {size, mtime}
     */
    private long[] stat(String path) {
        long[] out = new long[]{0, System.currentTimeMillis()};
        FileConnection fc = null;
        try {
            fc = (FileConnection) Connector.open(path);
            out[0] = fc.fileSize();
            long m = fc.lastModified();
            if (m > 0) {
                out[1] = m;
            }
        } catch (IOException e) {
            Log.add("scan: stat failed - " + Log.describe(e));
        } catch (SecurityException e) {
            Log.add("scan: stat denied - " + Log.describe(e));
        } catch (Throwable t) {
            Log.add("scan: stat error - " + Log.describe(t));
        } finally {
            closeQuietly(fc);
        }
        return out;
    }

    /**
     * Phase-2 helper: reads the first 16KB of a JPEG and returns the EXIF
     * capture date, or -1. The shared probe buffer keeps this flat.
     */
    private long probeExifDate(String path) {
        FileConnection fc = null;
        InputStream in = null;
        try {
            fc = (FileConnection) Connector.open(path);
            long size = fc.fileSize();
            if (size <= 0) {
                return -1;
            }
            int want = PROBE_LEN;
            if (size < want) want = (int) size;
            in = fc.openInputStream();
            int filled = readFully(in, probeBuf, want);
            if (filled == 0) {
                return -1;
            }
            long d = ExifThumb.extractDate(filled == probeBuf.length
                    ? probeBuf : trimmed(probeBuf, filled));
            if (d > 0) {
                return d;
            }
            // no date in the first 4KB — some cameras put the Exif IFD
            // deeper; retry once with the full 16KB before giving up
            if (size > PROBE_LEN && filled == PROBE_LEN) {
                int want2 = PROBE_LEN_MAX;
                if (size < want2) want2 = (int) size;
                filled = readFully(in, probeBuf, want2);
                if (filled > PROBE_LEN) {
                    return ExifThumb.extractDate(filled == probeBuf.length
                            ? probeBuf : trimmed(probeBuf, filled));
                }
            }
            return -1;
        } catch (Throwable t) {
            Log.add("scan: exif probe error - " + Log.describe(t));
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable t) {
                }
            }
            closeQuietly(fc);
        }
        return -1;
    }

    /** Reads up to `want` bytes into buf; returns bytes read. */
    private static int readFully(InputStream in, byte[] buf, int want) throws IOException {
        int filled = 0;
        while (filled < want) {
            int n = in.read(buf, filled, want - filled);
            if (n == -1) break;
            filled += n;
        }
        return filled;
    }

    private static byte[] trimmed(byte[] buf, int len) {
        byte[] tmp = new byte[len];
        System.arraycopy(buf, 0, tmp, 0, len);
        return tmp;
    }

    private static void closeQuietly(FileConnection fc) {
        if (fc != null) {
            try {
                fc.close();
            } catch (Throwable t) {
                // this KVM can throw bare Errors from close; never let
                // cleanup take down the worker
            }
        }
    }

    // ------------------------------------------------------------------
    // Upload dispatch
    // ------------------------------------------------------------------

    private void doUpload() {
        Log.add("upload: dispatch");
        ServerCfg cfg = app.getServerCfg();
        if (cfg == null || !cfg.isValid()) {
            app.uploadFinished(0, 0, 0, false, "No server configured", false);
            return;
        }
        int[] chosen = app.selectedFiles();
        Log.add("upload: " + String.valueOf(chosen.length) + " file(s) chosen");
        if (chosen.length == 0) {
            app.nothingSelected();
            return;
        }
        if (cfg.isNfs()) {
            doUploadNfs(cfg, chosen);
        } else {
            doUploadHttp(cfg, chosen);
        }
    }

    /**
     * Auto upload (app start + after watcher rescans): sends EVERYTHING
     * unsent — the manual Upload button is selection-only, but this path
     * must not inherit that rule. Silent when there is nothing to do.
     */
    private void doUploadAll() {
        ServerCfg cfg = app.getServerCfg();
        if (cfg == null || !cfg.isValid()) {
            Log.add("auto: no valid server configured");
            app.autoDone();
            return;
        }
        int[] chosen = app.allUnsentIndices();
        Log.add("auto: " + String.valueOf(chosen.length) + " file(s) unsent");
        if (chosen.length == 0) {
            app.autoDone();
            return;
        }
        if (cfg.isNfs()) {
            doUploadNfs(cfg, chosen);
        } else {
            doUploadHttp(cfg, chosen);
        }
    }

    // ------------------------------------------------------------------
    // NFS upload — same wire protocol and YYYY/MM/DD layout as albumX10
    // ------------------------------------------------------------------

    private void doUploadNfs(ServerCfg cfg, int[] chosen) {
        Vector paths = app.getPaths();
        LongList sizes = app.getSizes();
        LongList dates = app.getDates();
        Vector sent = app.getSent();

        MountClient mount = null;
        NfsClient nfs = null;
        byte[] rootHandle = null;

        int ok = 0;
        int failed = 0;
        int skipped = 0;

        app.uploadStarting(chosen.length);

        try {
            Log.add("upload: connecting to " + cfg.host + ", export "
                    + cfg.exportPath);
            mount = new MountClient(cfg);
            rootHandle = mount.mount(cfg.exportPath);
            nfs = new NfsClient(cfg);
            Log.add("upload: mounted (mountd port "
                    + String.valueOf(mount.getPort()) + ")");
        } catch (IOException e) {
            Log.add("upload: mount failed - " + Log.describe(e));
            app.uploadFinished(ok, chosen.length, skipped, false,
                    Log.describe(e), mode == UPLOAD);
            return;
        } catch (Throwable t) {
            Log.add("upload: mount failed - " + Log.describe(t));
            app.uploadFinished(ok, chosen.length, skipped, false,
                    Log.describe(t), mode == UPLOAD);
            return;
        }

        for (int c = 0; c < chosen.length; c++) {
            if (app.isStopRequested()) {
                break;
            }
            String path = (String) paths.elementAt(chosen[c]);
            String name = path.substring(path.lastIndexOf('/') + 1);
            String marker = name + "|" + String.valueOf(sizes.get(chosen[c]));

            boolean alreadySent = app.isMarkerSent(marker);
            if (alreadySent) {
                skipped++;
                continue;
            }

            app.uploadProgress(c, chosen.length, name, 0, 0, sizes.get(chosen[c]));
            Log.add("upload: start " + name + " ("
                    + String.valueOf(sizes.get(chosen[c])) + " B)");

            int result;
            try {
                result = uploadNfsFile(nfs, rootHandle, path, name,
                        sizes.get(chosen[c]), dates.get(chosen[c]), c, chosen.length);
            } catch (Throwable t) {
                Log.add("upload: " + name + " failed - " + Log.describe(t)
                        + " - reconnecting once");
                // server connection may have died — reconnect once and retry
                disconnectQuietly(nfs, mount, cfg);
                try {
                    mount = new MountClient(cfg);
                    rootHandle = mount.mount(cfg.exportPath);
                    nfs = new NfsClient(cfg);
                    result = uploadNfsFile(nfs, rootHandle, path, name,
                            sizes.get(chosen[c]), dates.get(chosen[c]), c, chosen.length);
                } catch (Throwable t2) {
                    Log.add("upload: retry failed - " + Log.describe(t2));
                    app.uploadFinished(ok, failed + (chosen.length - c), skipped,
                            app.isStopRequested(), Log.describe(t2),
                            mode == UPLOAD);
                    disconnectQuietly(nfs, mount, cfg);
                    return;
                }
            }

            if (result == 0) {
                ok++;
                app.addSentMarker(marker);
                Log.add("upload: ok " + name);
            } else if (result == 1) {
                // duplicate on server (same name+size) — count as sent
                ok++;
                app.addSentMarker(marker);
                Log.add("upload: duplicate on server, skipped " + name);
            }
        }

        disconnectQuietly(nfs, mount, cfg);
        app.uploadFinished(ok, failed, skipped, app.isStopRequested(), null,
                mode == UPLOAD);
    }

    /**
     * @return 0 = uploaded, 1 = duplicate skipped
     */
    private int uploadNfsFile(NfsClient nfs, byte[] rootHandle, String path,
                              String name, long totalBytes, long dateMillis,
                              int index, int count) throws IOException {
        int lastPct = -1;

        Calendar cal = Calendar.getInstance();
        cal.setTime(new Date(dateMillis));
        String year = pad(cal.get(Calendar.YEAR), 4);
        String month = pad(cal.get(Calendar.MONTH) + 1, 2);
        String day = pad(cal.get(Calendar.DAY_OF_MONTH), 2);

        byte[] yearHandle = lookupOrMkdir(nfs, rootHandle, year);
        byte[] monthHandle = lookupOrMkdir(nfs, yearHandle, month);
        byte[] dayHandle = lookupOrMkdir(nfs, monthHandle, day);

        // duplicate detection: same name with same size already on the server
        byte[] existing = nfs.lookupOptional(dayHandle, name);
        if (existing != null) {
            NfsClient.NfsFileAttributes attrs = nfs.getattr(existing);
            if (attrs.size == totalBytes) {
                return 1;
            }
        }

        byte[] fileHandle = nfs.create(dayHandle, name);
        boolean committed = false;
        FileConnection fc = null;
        InputStream in = null;
        try {
            fc = (FileConnection) Connector.open(path);
            in = fc.openInputStream();

            byte[] buf = new byte[NFS_CHUNK];
            long offset = 0;
            int n = in.read(buf);
            while (n != -1) {
                if (app.isStopRequested()) {
                    throw new IOException("stopped");
                }
                byte[] writeData;
                if (n < NFS_CHUNK) {
                    writeData = new byte[n];
                    System.arraycopy(buf, 0, writeData, 0, n);
                } else {
                    writeData = buf;
                }
                nfs.write(fileHandle, offset, writeData, writeData.length);
                offset += n;
                // throttle UI updates: a Runnable + repaint per 16KB chunk
                // janks the KVM event thread; only report percent changes
                int pct = totalBytes > 0 ? (int) ((offset * 100) / totalBytes) : 100;
                if (pct != lastPct || offset == totalBytes) {
                    app.uploadProgress(index, count, name, pct, offset, totalBytes);
                    lastPct = pct;
                }
                n = in.read(buf);
            }
            nfs.commit(fileHandle);
            committed = true;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException e) {
                }
            }
            closeQuietly(fc);
            if (!committed) {
                // a failed WRITE must not leave the file open on the
                // server — best-effort commit, never masks the error
                try {
                    nfs.commit(fileHandle);
                } catch (Throwable t) {
                }
            }
        }
        return 0;
    }

    private byte[] lookupOrMkdir(NfsClient nfs, byte[] parentHandle, String name)
            throws IOException {
        byte[] handle = nfs.lookupOptional(parentHandle, name);
        if (handle != null) {
            return handle;
        }
        try {
            return nfs.mkdir(parentHandle, name);
        } catch (IOException e) {
            handle = nfs.lookupOptional(parentHandle, name);
            if (handle != null) {
                return handle;
            }
            throw e;
        }
    }

    private void disconnectQuietly(NfsClient nfs, MountClient mount, ServerCfg cfg) {
        if (nfs != null) {
            try {
                nfs.disconnect();
            } catch (Throwable t) {
            }
        }
        if (mount != null) {
            try {
                mount.unmount(cfg.exportPath);
            } catch (Throwable t) {
                // best effort — never let cleanup kill the batch result
            }
            try {
                mount.disconnect();
            } catch (Throwable t) {
            }
        }
    }

    private static String pad(int v, int width) {
        String s = String.valueOf(v);
        while (s.length() < width) {
            s = "0" + s;
        }
        return s;
    }

    // ------------------------------------------------------------------
    // HTTP upload fallback (plain upload to serve.py — no date folders)
    // ------------------------------------------------------------------

    private void doUploadHttp(ServerCfg cfg, int[] chosen) {
        Vector paths = app.getPaths();
        Vector sent = app.getSent();

        int ok = 0;
        int failed = 0;
        int skipped = 0;

        app.uploadStarting(chosen.length);

        for (int c = 0; c < chosen.length; c++) {
            if (app.isStopRequested()) {
                break;
            }
            String path = (String) paths.elementAt(chosen[c]);
            String name = path.substring(path.lastIndexOf('/') + 1);
            long size = app.getSizes().get(chosen[c]);
            String marker = name + "|" + String.valueOf(size);

            if (app.isMarkerSent(marker)) {
                skipped++;
                continue;
            }

            app.uploadProgress(c, chosen.length, name, 0, 0, size);
            try {
                if (uploadHttpFile(cfg.httpUrl, path, name, size, c, chosen.length)) {
                    ok++;
                    app.addSentMarker(marker);
                } else {
                    failed++;
                }
            } catch (IOException e) {
                failed++;
            } catch (SecurityException e) {
                failed++;
            }
        }
        app.uploadFinished(ok, failed, skipped, app.isStopRequested(), null,
                mode == UPLOAD);
    }

    private boolean uploadHttpFile(String url, String path, String name,
                                   long size, int index, int count) throws IOException {
        HttpConnection http = null;
        InputStream in = null;
        OutputStream out = null;
        FileConnection fc = null;
        try {
            fc = (FileConnection) Connector.open(path);
            if (!fc.exists()) {
                return false;
            }
            size = fc.fileSize();

            String sep = url.indexOf('?') >= 0 ? "&" : "?";
            http = (HttpConnection) Connector.open(url + sep + "name=" + urlEncode(name));
            http.setRequestMethod(HttpConnection.POST);
            http.setRequestProperty("Content-Type", "application/octet-stream");
            http.setRequestProperty("Content-Length", String.valueOf(size));

            out = http.openOutputStream();
            in = fc.openInputStream();

            byte[] buf = new byte[HTTP_CHUNK];
            long total = 0;
            int n = in.read(buf);
            while (n != -1) {
                if (app.isStopRequested()) {
                    return false;
                }
                out.write(buf, 0, n);
                total += n;
                int pct = size > 0 ? (int) ((total * 100) / size) : 100;
                app.uploadProgress(index, count, name, pct, total, size);
                n = in.read(buf);
            }
            out.flush();
            int rc = http.getResponseCode();
            return rc >= 200 && rc < 300;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException e) {
                }
            }
            if (out != null) {
                try {
                    out.close();
                } catch (IOException e) {
                }
            }
            closeQuietly(fc);
            if (http != null) {
                try {
                    http.close();
                } catch (IOException e) {
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Connection test: mount + list exports
    // ------------------------------------------------------------------

    private void doTest() {
        ServerCfg cfg = app.getServerCfg();
        if (cfg == null || !cfg.isNfs()) {
            app.testFinished("Test only applies to NFS servers", false);
            return;
        }
        MountClient mount = null;
        try {
            Log.add("test: connecting to " + cfg.host + " (uid "
                    + String.valueOf(cfg.uid) + ")");
            mount = new MountClient(cfg);
            app.testStep("Connected (mountd on port "
                    + String.valueOf(mount.getPort()) + ")\nMounting "
                    + cfg.exportPath + "…");
            Log.add("test: mountd reachable on port "
                    + String.valueOf(mount.getPort()) + ", mounting "
                    + cfg.exportPath);
            byte[] fh = mount.mount(cfg.exportPath);
            if (fh == null || fh.length == 0) {
                mount.disconnect();
                mount = null;
                Log.add("test: mount returned no file handle");
                app.testFinished("Mount returned no file handle", false);
                return;
            }
            String msg = "OK — mounted " + cfg.exportPath
                    + "\nroot handle: " + String.valueOf(fh.length) + " bytes";
            try {
                Vector exports = mount.exports();
                msg = msg + "\n" + String.valueOf(exports.size())
                        + " export(s) visible";
            } catch (IOException e) {
                Log.add("test: exports listing failed - " + Log.describe(e));
            }
            try {
                mount.unmount(cfg.exportPath);
            } catch (Throwable t) {
            }
            mount.disconnect();
            mount = null;
            Log.add("test: OK");
            app.testFinished(msg, true);
        } catch (IOException e) {
            Log.add("test: failed - " + Log.describe(e));
            if (mount != null) {
                mount.disconnect();
            }
            app.testFinished("Failed: " + Log.describe(e)
                    + "\n\nCheck:\n- host IP + same WiFi network\n"
                    + "- ports 111 (rpcbind) and mountd open\n"
                    + "- export path matches the server", false);
        } catch (Throwable t) {
            // KVMs can throw bare Errors for connection failures
            Log.add("test: failed - " + Log.describe(t));
            if (mount != null) {
                mount.disconnect();
            }
            app.testFinished("Failed: " + Log.describe(t)
                    + "\n\nThis is often the KVM rejecting the connection."
                    + "\nEnable Debug mode in Settings and watch the log"
                    + " for details.", false);
        }
    }

    private static String urlEncode(String s) {
        StringBuffer sb = new StringBuffer();
        String hex = "0123456789ABCDEF";
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')
                    || (ch >= '0' && ch <= '9')
                    || ch == '.' || ch == '-' || ch == '_' || ch == '~') {
                sb.append(ch);
            } else {
                sb.append('%');
                sb.append(hex.charAt((ch >> 4) & 0x0F));
                sb.append(hex.charAt(ch & 0x0F));
            }
        }
        return sb.toString();
    }
}
