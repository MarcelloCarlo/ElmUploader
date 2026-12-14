import java.util.Vector;

/**
 * Compile-time stand-in for the real ElmUploader MIDlet in the desktop
 * preview harness (test/preview). Only the surface ThumbGrid touches —
 * the real class is a MIDlet and needs the whole app to compile.
 * Development only; never shipped to the phone.
 */
public class ElmUploader {

    private final Vector paths;
    private boolean busy = false;

    public ElmUploader(Vector paths) {
        this.paths = paths;
    }

    public Vector getPaths() {
        return paths;
    }

    public boolean isBusy() {
        return busy;
    }
}
