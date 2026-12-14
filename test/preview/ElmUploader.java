import java.util.Vector;

/**
 * Compile-time stand-in for the ElmUploader MIDlet in desktop tests.
 * Serves both the Worker compile tests (full surface) and the GridPreview
 * harness (constructor with paths). Development only; never shipped.
 */
public class ElmUploader {

    private Vector paths = new Vector();
    private Vector sent = new Vector();
    private LongList sizes = new LongList();
    private LongList dates = new LongList();
    private boolean stopRequested = false;
    private boolean busy = false;

    /** GridPreview harness constructor. */
    public ElmUploader(Vector paths) {
        this.paths = paths;
    }

    /** Worker compile-test constructor. */
    public ElmUploader() {
    }

    Vector getPaths() { return paths; }
    Vector getSent() { return sent; }
    LongList getSizes() { return sizes; }
    LongList getDates() { return dates; }
    boolean isStopRequested() { return stopRequested; }
    boolean isBusy() { return busy; }

    ThumbGrid getGrid() { return null; }
    ServerCfg getServerCfg() { return null; }

    void headerStatus(String msg) {}
    void uploadStarting(int count) {}
    void uploadProgress(int i, int n, String name, int pct, long a, long b) {}
    void uploadFinished(int ok, int failed, int skipped, boolean stopped,
                        String error, boolean quiet) {}
    void nothingSelected() {}
    void autoDone() {}
    void gridReady() {}
    void scanFinished() {}
    void workerDied(int mode, String what) {}
    void forceIdle() {}
    void setWatchBaseline(int n, boolean capped) {}
    int[] selectedFiles() { return new int[0]; }
    int[] allUnsentIndices() { return new int[0]; }
    boolean isMarkerSent(String marker) { return false; }
    void addSentMarker(String marker) {}
    void testFinished(String msg, boolean ok) {}
    void testStep(String msg) {}
}
