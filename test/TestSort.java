import java.util.Vector;

/** Desktop check of the new sort permutation apply + LongList. */
public class TestSort {
    public static void main(String[] args) throws Exception {
        // build shuffled data via reflection into Worker's static method
        Vector paths = new Vector();
        LongList sizes = new LongList();
        LongList dates = new LongList();
        java.util.Random rnd = new java.util.Random(1234);
        int n = 5000;
        for (int i = 0; i < n; i++) {
            paths.addElement("file" + i + ".jpg");
            sizes.add(rnd.nextLong() & 0x7FFFFFFFL);
            dates.add(rnd.nextLong() & 0x7FFFFFFFL);
        }
        // snapshot originals
        String[] p0 = new String[n];
        long[] s0 = new long[n];
        long[] d0 = new long[n];
        for (int i = 0; i < n; i++) {
            p0[i] = (String) paths.elementAt(i);
            s0[i] = sizes.get(i);
            d0[i] = dates.get(i);
        }
        java.lang.reflect.Method m = Worker.class.getDeclaredMethod(
            "sortNewestFirst", Vector.class, LongList.class, LongList.class);
        m.setAccessible(true);
        long t0 = System.currentTimeMillis();
        m.invoke(null, paths, sizes, dates);
        long dt = System.currentTimeMillis() - t0;
        // verify: dates descending, and each (path,size,date) triple intact
        boolean ok = true;
        for (int i = 1; i < n; i++) {
            if (dates.get(i - 1) < dates.get(i)) { ok = false; System.out.println("ORDER FAIL at " + i); break; }
        }
        // triple integrity: find each original triple
        java.util.Hashtable expect = new java.util.Hashtable();
        for (int i = 0; i < n; i++) {
            expect.put(p0[i] + "|" + s0[i], new Long(d0[i]));
        }
        for (int i = 0; i < n; i++) {
            String key = paths.elementAt(i) + "|" + sizes.get(i);
            Long want = (Long) expect.get(key);
            if (want == null || want.longValue() != dates.get(i)) {
                ok = false;
                System.out.println("TRIPLE FAIL at " + i + ": " + key);
                break;
            }
        }
        System.out.println((ok ? "PASS" : "FAIL") + " sort of " + n + " items in " + dt + " ms");
        if (!ok) System.exit(1);
    }
}
