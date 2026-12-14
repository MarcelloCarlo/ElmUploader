import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Calendar;

/**
 * Desktop harness for the MIDlet NFS client — compiles the unmodified
 * client sources against the java.net.Socket shim and runs the same
 * upload flow the phone performs:
 *
 *   mount -> lookupOrMkdir YYYY/MM/DD -> dedup by size -> create ->
 *   chunked WRITE -> COMMIT -> GETATTR verify -> unmount
 *
 * Usage: java TestNfs <host> <export-path> [local-file]
 * Run it before installing on the phone to confirm the server accepts
 * the AUTH_SYS credentials and the wire format end to end.
 */
public class TestNfs {

    static final int CHUNK = 16384; // same as the MIDlet

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("usage: java TestNfs <host> <export-path> [local-file]");
            System.out.println("  No file given: uploads a tiny test payload as elm-test.jpg");
            System.exit(2);
        }
        String host = args[0];
        String export = args[1];
        File local = args.length >= 3 ? new File(args[2]) : null;
        String name = local != null ? local.getName() : "elm-test.jpg";
        long size = local != null ? local.length() : 20;

        ServerCfg cfg = new ServerCfg();
        cfg.host = host;
        cfg.exportPath = export;

        MountClient mount = new MountClient(cfg);
        byte[] root = mount.mount(export);
        System.out.println("mounted " + export + " (root handle: " + root.length + " bytes)");

        NfsClient nfs = new NfsClient(cfg);

        Calendar cal = Calendar.getInstance();
        String year = String.format("%04d", cal.get(Calendar.YEAR));
        String month = String.format("%02d", cal.get(Calendar.MONTH) + 1);
        String day = String.format("%02d", cal.get(Calendar.DAY_OF_MONTH));

        byte[] yearH = lookupOrMkdir(nfs, root, year);
        byte[] monthH = lookupOrMkdir(nfs, yearH, month);
        byte[] dayH = lookupOrMkdir(nfs, monthH, day);
        System.out.println("date dir ready: " + year + "/" + month + "/" + day);

        // duplicate detection, same as the MIDlet
        byte[] existing = nfs.lookupOptional(dayH, name);
        if (existing != null) {
            NfsClient.NfsFileAttributes a = nfs.getattr(existing);
            System.out.println("server already has " + name + ": " + a.size + " bytes");
            if (a.size == size) {
                System.out.println("PASS — duplicate detected, dedup works");
                nfs.disconnect();
                mount.unmount(export);
                mount.disconnect();
                return;
            }
            System.out.println("size differs, re-uploading (create truncates)");
        }

        byte[] fh = nfs.create(dayH, name);
        InputStream in = local != null
                ? new FileInputStream(local)
                : new ByteArrayInputStream("elm-nfs-test-payload".getBytes("UTF-8"));
        try {
            byte[] buf = new byte[CHUNK];
            long off = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                byte[] w = n == buf.length ? buf : Arrays.copyOf(buf, n);
                nfs.write(fh, off, w, w.length);
                off += n;
            }
        } finally {
            in.close();
        }
        nfs.commit(fh);

        NfsClient.NfsFileAttributes attrs = nfs.getattr(nfs.lookup(dayH, name));
        System.out.println("server reports " + attrs.size + " bytes (local: " + size + ")");
        boolean pass = attrs.size == size;

        nfs.disconnect();
        mount.unmount(export);
        mount.disconnect();
        System.out.println(pass ? "PASS" : "FAIL — size mismatch");
        if (!pass) {
            System.exit(1);
        }
    }

    static byte[] lookupOrMkdir(NfsClient nfs, byte[] parent, String name)
            throws IOException {
        byte[] h = nfs.lookupOptional(parent, name);
        if (h != null) {
            return h;
        }
        try {
            return nfs.mkdir(parent, name);
        } catch (IOException e) {
            h = nfs.lookupOptional(parent, name);
            if (h != null) {
                return h;
            }
            throw e;
        }
    }
}
