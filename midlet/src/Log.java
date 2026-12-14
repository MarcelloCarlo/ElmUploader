import java.util.Calendar;
import java.util.Date;

/**
 * Internal debug log — a small ring buffer of timestamped lines, fed by
 * the worker, the RPC layer and the debug server, and served over the
 * LAN by DebugServer (status page + live tail).
 *
 * All methods are static synchronized: MIDP networking, the thumbnail
 * loader and the AMS all call this from different threads.
 */
public class Log {

    private static final int CAP = 1024;

    private static String[] lines = new String[256];
    private static int[] seqs = new int[256];
    private static int count = 0;
    private static int nextSeq = 0;

    public static synchronized void add(String msg) {
        if (count == lines.length) {
            // drop the oldest half when the buffer is full
            int keep = count / 2;
            System.arraycopy(lines, count - keep, lines, 0, keep);
            System.arraycopy(seqs, count - keep, seqs, 0, keep);
            count = keep;
        }
        lines[count] = stamp() + " " + msg;
        seqs[count] = nextSeq;
        count++;
        nextSeq++;
    }

    /** KVM exceptions often carry null messages — this always yields text. */
    public static String describe(Throwable t) {
        if (t == null) {
            return "unknown";
        }
        String m = t.getMessage();
        if (m != null && m.length() > 0) {
            return t.getClass().getName() + ": " + m;
        }
        return t.getClass().getName();
    }

    public static synchronized int size() {
        return count;
    }

    public static synchronized String get(int i) {
        return lines[i];
    }

    /** Newest sequence number handed out (entries carry seq < newestSeq). */
    public static synchronized int newestSeq() {
        return nextSeq;
    }

    /**
     * Appends every entry with seq >= fromSeq to out and returns the new
     * high-water mark. Used by the /tail stream.
     */
    public static synchronized int appendSince(int fromSeq, StringBuffer out) {
        for (int i = 0; i < count; i++) {
            if (seqs[i] >= fromSeq) {
                out.append(lines[i]);
                out.append('\n');
            }
        }
        return nextSeq;
    }

    public static synchronized void dumpInto(StringBuffer out) {
        for (int i = 0; i < count; i++) {
            out.append(lines[i]);
            out.append('\n');
        }
    }

    /** The newest maxLines entries (for the on-device log viewer). */
    public static synchronized void dumpTail(StringBuffer out, int maxLines) {
        int from = count - maxLines;
        if (from < 0) from = 0;
        for (int i = from; i < count; i++) {
            out.append(lines[i]);
            out.append('\n');
        }
    }

    private static String stamp() {
        Calendar cal = Calendar.getInstance();
        cal.setTime(new Date(System.currentTimeMillis()));
        return "[" + pad(cal.get(Calendar.HOUR_OF_DAY), 2)
                + ":" + pad(cal.get(Calendar.MINUTE), 2)
                + ":" + pad(cal.get(Calendar.SECOND), 2) + "]";
    }

    private static String pad(int v, int width) {
        String s = String.valueOf(v);
        while (s.length() < width) {
            s = "0" + s;
        }
        return s;
    }
}
