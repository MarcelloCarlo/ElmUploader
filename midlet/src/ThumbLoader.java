import java.io.IOException;
import java.io.InputStream;

import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.lcdui.Image;

/**
 * Loads grid thumbnails on a background thread. For each visible file it
 * reads only the first 64KB of the JPEG, extracts the EXIF thumbnail
 * (ExifThumb) and downscales it to cell size — the full photo is never
 * decoded, so the KVM heap stays flat regardless of image count.
 *
 * The cache outside [visible - margin, visible + margin] is dropped on
 * page scroll to bound memory.
 */
public class ThumbLoader implements Runnable {

    static final int PREFIX_LEN = 65536;

    private ThumbGrid grid;
    private Thread thread;
    private final Object lock = new Object();
    private int reqStart = -1;
    private int reqEnd = -1;
    private boolean stopped = false;

    ThumbLoader(ThumbGrid grid) {
        this.grid = grid;
        thread = new Thread(this);
        thread.start();
    }

    /** Ask for thumbnails covering [start, end) (may reorder/merge). */
    void request(int start, int end) {
        if (start >= end) return;
        synchronized (lock) {
            reqStart = start;
            reqEnd = end;
            lock.notifyAll();
        }
    }

    void reset() {
        synchronized (lock) {
            reqStart = -1;
            reqEnd = -1;
        }
    }

    void stop() {
        synchronized (lock) {
            stopped = true;
            lock.notifyAll();
        }
    }

    public void run() {
        while (true) {
            int start;
            int end;
            synchronized (lock) {
                // Never read file content while a scan/upload runs: on SE,
                // two threads triggering the file-read permission system
                // at once makes the KVM throw a bare java.lang.Error.
                while (!stopped && (reqStart < 0 || grid == null
                        || !grid.isDataReady() || grid.isAppBusy())) {
                    try {
                        lock.wait(1000);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (stopped) return;
                start = reqStart;
                end = reqEnd;
                reqStart = -1;
                reqEnd = -1;
            }
            for (int i = start; i < end; i++) {
                synchronized (lock) {
                    if (stopped) return;
                }
                if (grid.isAppBusy()) {
                    // park the remaining range and retry when idle
                    synchronized (lock) {
                        reqStart = i;
                        reqEnd = end;
                    }
                    break;
                }
                if (grid.getThumbState(i) == ThumbGrid.STATE_MISSING) {
                    loadOne(i);
                }
            }
        }
    }

    private void loadOne(int index) {
        Image thumb = null;
        try {
            String path = grid.getPath(index);
            byte[] prefix = readPrefix(path);
            byte[] thumbBytes = ExifThumb.extract(prefix);
            if (thumbBytes != null) {
                Image full = Image.createImage(thumbBytes, 0, thumbBytes.length);
                thumb = ThumbGrid.scaleToFit(full, grid.getThumbBox());
            }
        } catch (Throwable t) {
            thumb = null;
        }
        // state 2 = failed (don't retry); still null image -> placeholder
        grid.setThumb(index, thumb, thumb != null);
        grid.repaintCell(index);
    }

    /**
     * Reads the first PREFIX_LEN bytes (or the whole file if shorter).
     * The EXIF thumbnail always sits near the front of camera JPEGs.
     */
    private byte[] readPrefix(String path) throws IOException {
        FileConnection fc = null;
        InputStream in = null;
        try {
            fc = (FileConnection) Connector.open(path);
            long size = fc.fileSize();
            int want = PREFIX_LEN;
            if (size < want) want = (int) size;
            if (want <= 0) return new byte[0];

            byte[] buf = new byte[want];
            in = fc.openInputStream();
            int filled = 0;
            while (filled < want) {
                int n = in.read(buf, filled, want - filled);
                if (n == -1) break;
                filled += n;
            }
            if (filled == want) return buf;

            byte[] out = new byte[filled];
            System.arraycopy(buf, 0, out, 0, filled);
            return out;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException e) {
                }
            }
            if (fc != null) {
                try {
                    fc.close();
                } catch (IOException e) {
                }
            }
        }
    }
}
