/**
 * Growable long[] — Vector can't hold primitives without boxing, and CLDC
 * has no autoboxing. Used for per-file sizes and dates during scans.
 */
public class LongList {

    private long[] data = new long[16];
    private int size;

    public LongList() {
    }

    /** Pre-sized constructor (avoids repeated grow-copies when the
     *  final size is known, e.g. the sort's temp lists). */
    public LongList(int capacity) {
        data = new long[capacity < 1 ? 1 : capacity];
    }

    public void add(long v) {
        if (size == data.length) {
            long[] nd = new long[data.length * 2];
            System.arraycopy(data, 0, nd, 0, size);
            data = nd;
        }
        data[size] = v;
        size++;
    }

    public long get(int i) {
        return data[i];
    }

    public void set(int i, long v) {
        data[i] = v;
    }

    public int size() {
        return size;
    }

    public void clear() {
        size = 0;
    }
}
