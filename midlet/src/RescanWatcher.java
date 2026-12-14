import java.io.IOException;
import java.util.Enumeration;

import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;

/**
 * Detects new photos while the app is active or minimized.
 *
 * J2ME has no filesystem-watch API, so this is a lightweight poller:
 * every 30s it re-walks the directory tree counting image entries
 * (directory listings only — no per-file opens, so a big card costs a
 * few hundred milliseconds). When the count differs from the last full
 * scan, it triggers a rescan; with auto upload enabled the new photo
 * then syncs on its own.
 *
 * Capturing a photo to the card typically shows up within one interval.
 * While minimized it keeps working as long as the firmware keeps the
 * midlet running (same rule as background uploads).
 */
public class RescanWatcher implements Runnable {

    static final long INTERVAL = 30000L;
    static final int MAX_DEPTH = 6;

    private ElmUploader app;
    private Thread thread;
    private volatile boolean running = false;
    private volatile int baseline = -1;
    private final Object pokeLock = new Object();
    private boolean poked = false;

    public RescanWatcher(ElmUploader app) {
        this.app = app;
    }

    public boolean isRunning() {
        return running;
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        thread = new Thread(this);
        thread.start();
        Log.add("watch: started (30s interval)");
    }

    public void stop() {
        running = false;
        baseline = -1;
        // wake the poll loop out of its interval sleep so the thread
        // exits now, not up to 30s later (a lingering listing during
        // AMS shutdown can throw a bare Error on this KVM)
        poke();
    }

    /** Called after each full scan; -1 baseline means "wait for a scan". */
    public void setBaseline(int n) {
        baseline = n;
    }

    public boolean hasBaseline() {
        return baseline >= 0;
    }

    /** Immediate count check (used on app resume — cheap instead of a
     *  full rescan). Wakes the poll loop out of its interval sleep. */
    public void poke() {
        synchronized (pokeLock) {
            poked = true;
            pokeLock.notifyAll();
        }
    }

    public void run() {
        while (running) {
            synchronized (pokeLock) {
                if (!poked) {
                    try {
                        pokeLock.wait(INTERVAL);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                poked = false;
            }
            if (!running) {
                return;
            }
            // never compete with a running scan or upload
            if (app.isBusy()) {
                continue;
            }
            if (baseline < 0) {
                app.requestRescan();
                continue;
            }
            int count;
            try {
                count = countImages();
            } catch (Throwable t) {
                continue;   // transient (permission prompt, card busy)
            }
            if (count != baseline) {
                Log.add("watch: image count " + String.valueOf(baseline)
                        + " -> " + String.valueOf(count) + ", rescanning");
                app.requestRescan();
            }
        }
    }

    // ------------------------------------------------------------------
    // Cheap count walk — mirrors the scanner's traversal (same depth and
    // extensions) but only lists directories, never opens files.
    // ------------------------------------------------------------------

    private int countImages() {
        int total = 0;
        Enumeration roots = FileSystemRegistry.listRoots();
        while (roots.hasMoreElements()) {
            String root = (String) roots.nextElement();
            total += countDir("file:///" + root, 0);
        }
        return total;
    }

    private int countDir(String dirUrl, int depth) {
        if (depth > MAX_DEPTH) {
            return 0;
        }
        FileConnection fc = null;
        int count = 0;
        try {
            fc = (FileConnection) Connector.open(dirUrl);
            if (!fc.exists() || !fc.isDirectory()) {
                return 0;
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
                String lower = name.toLowerCase();
                if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                        || lower.endsWith(".png")) {
                    count++;
                } else if (depth < MAX_DEPTH) {
                    count += countDir(dirUrl + name + "/", depth + 1);
                }
            }
        } catch (Throwable t) {
            // ignore — a permission prompt or busy card shouldn't crash the watch
        } finally {
            if (fc != null) {
                try {
                    fc.close();
                } catch (IOException e) {
                }
            }
        }
        return count;
    }
}
