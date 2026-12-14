import javax.microedition.rms.RecordStore;
import javax.microedition.rms.RecordStoreException;

/**
 * Server configuration — the J2ME counterpart of albumX10's ServerConfig.
 * One server, persisted as record 1 of the "ElmUploader" record store.
 * Record 2 is the sent-file marker list (see ElmUploader).
 *
 * NFS v3 has no username/password authentication — AUTH_SYS carries a
 * numeric uid/gid plus a hostname, so those are the "credentials" here.
 * Set uid/gid to the account your NFS server maps uploads to.
 *
 * Serialized as newline-separated fields (forward- and backward-compatible;
 * missing trailing fields keep their defaults):
 *   type \n host \n exportPath \n httpUrl \n uid \n gid \n authName
 *       \n autoUpload(0|1) \n autoHours
 */
public class ServerCfg {

    public static final int TYPE_NFS = 0;
    public static final int TYPE_HTTP = 1;

    private static final String STORE = "ElmUploader";

    public int type = TYPE_NFS;
    public String host = "";
    public String exportPath = "";
    public String httpUrl = "";
    public int uid = 65534;         // AUTH_SYS credential, was hardcoded
    public int gid = 65534;         // nobody/nogroup like albumX10
    public String authName = "j10i";
    public boolean autoUpload = false;  // upload unsent files whenever
                                        // the app starts
    public int autoHours = 0;           // 0 = no alarm; otherwise wake the
                                        // app every N hours via PushRegistry
    public boolean debug = false;       // DebugServer on the LAN
    public int debugPort = 8081;
    public boolean autoRescan = true;   // watch for new photos while the
                                        // app runs (polls every 30s)

    public boolean isNfs() {
        return type == TYPE_NFS;
    }

    public boolean isValid() {
        if (type == TYPE_NFS) {
            return host.length() > 0 && exportPath.length() > 0;
        }
        return httpUrl.length() > 0;
    }

    public String describe() {
        if (type == TYPE_HTTP) {
            return httpUrl;
        }
        return "nfs://" + host + (exportPath.startsWith("/") ? "" : "/")
                + exportPath + " (uid " + String.valueOf(uid) + ")";
    }

    public String serialize() {
        return type + "\n" + host + "\n" + exportPath + "\n" + httpUrl
                + "\n" + String.valueOf(uid) + "\n" + String.valueOf(gid)
                + "\n" + authName
                + "\n" + (autoUpload ? "1" : "0")
                + "\n" + String.valueOf(autoHours)
                + "\n" + (debug ? "1" : "0")
                + "\n" + String.valueOf(debugPort)
                + "\n" + (autoRescan ? "1" : "0");
    }

    public static ServerCfg deserialize(String s) {
        ServerCfg cfg = new ServerCfg();
        int a = s.indexOf('\n');
        if (a < 0) return cfg;
        cfg.type = parseInt(s.substring(0, a), TYPE_NFS);
        int b = s.indexOf('\n', a + 1);
        if (b < 0) return cfg;
        cfg.host = s.substring(a + 1, b);
        int c = s.indexOf('\n', b + 1);
        if (c < 0) return cfg;
        cfg.exportPath = s.substring(b + 1, c);
        int d = s.indexOf('\n', c + 1);
        if (d < 0) return cfg;
        cfg.httpUrl = s.substring(c + 1, d);
        // --- fields below may be absent in records written by older builds
        int e = s.indexOf('\n', d + 1);
        if (e < 0) return cfg;
        cfg.uid = parseInt(s.substring(d + 1, e), 65534);
        int f = s.indexOf('\n', e + 1);
        if (f < 0) return cfg;
        cfg.gid = parseInt(s.substring(e + 1, f), 65534);
        int g = s.indexOf('\n', f + 1);
        if (g < 0) return cfg;
        cfg.authName = s.substring(f + 1, g);
        int h = s.indexOf('\n', g + 1);
        if (h < 0) return cfg;
        cfg.autoUpload = "1".equals(s.substring(g + 1, h));
        int i2 = s.indexOf('\n', h + 1);
        if (i2 < 0) {
            cfg.autoHours = parseInt(s.substring(h + 1), 0);
            return cfg;
        }
        cfg.autoHours = parseInt(s.substring(h + 1, i2), 0);
        int j2 = s.indexOf('\n', i2 + 1);
        if (j2 < 0) {
            cfg.debug = "1".equals(s.substring(i2 + 1));
            return cfg;
        }
        cfg.debug = "1".equals(s.substring(i2 + 1, j2));
        int k2 = s.indexOf('\n', j2 + 1);
        if (k2 < 0) {
            cfg.debugPort = parseInt(s.substring(j2 + 1), 8081);
            return cfg;
        }
        cfg.debugPort = parseInt(s.substring(j2 + 1, k2), 8081);
        if (cfg.debugPort <= 0) {
            cfg.debugPort = 8081;
        }
        // autoRescan is absent in older records — keeps its default (true)
        cfg.autoRescan = "1".equals(s.substring(k2 + 1));
        return cfg;
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Returns the stored config, or null if none saved yet. */
    public static ServerCfg load() {
        RecordStore rs = null;
        try {
            rs = RecordStore.openRecordStore(STORE, true);
            if (rs.getNumRecords() >= 1) {
                byte[] data = rs.getRecord(1);
                if (data != null && data.length > 0) {
                    return deserialize(new String(data));
                }
            }
        } catch (RecordStoreException e) {
        } finally {
            closeQuietly(rs);
        }
        return null;
    }

    public void save() {
        RecordStore rs = null;
        try {
            rs = RecordStore.openRecordStore(STORE, true);
            byte[] data = serialize().getBytes();
            if (rs.getNumRecords() >= 1) {
                rs.setRecord(1, data, 0, data.length);
            } else {
                rs.addRecord(data, 0, data.length);
            }
        } catch (RecordStoreException e) {
        } finally {
            closeQuietly(rs);
        }
    }

    /** Makes sure record 1 exists (possibly empty) so sent markers can be record 2. */
    public static void ensureRecordLayout() {
        RecordStore rs = null;
        try {
            rs = RecordStore.openRecordStore(STORE, true);
            while (rs.getNumRecords() < 1) {
                byte[] pad = new byte[0];
                rs.addRecord(pad, 0, 0);
            }
        } catch (RecordStoreException e) {
        } finally {
            closeQuietly(rs);
        }
    }

    private static void closeQuietly(RecordStore rs) {
        if (rs != null) {
            try {
                rs.closeRecordStore();
            } catch (RecordStoreException e) {
            }
        }
    }
}
