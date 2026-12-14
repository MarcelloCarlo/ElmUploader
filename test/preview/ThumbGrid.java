/**
 * Compile-time stand-in for the ThumbGrid Canvas in desktop tests.
 * Development only; never shipped.
 */
public class ThumbGrid {

    public static final int STATE_MISSING = 0;

    public void setCount(int n) {}
    public void setFile(int i, boolean sent) {}
    public void dataReady() {}
    public void refreshSent(boolean[] flags) {}
    public void evictThumbs() {}
}
