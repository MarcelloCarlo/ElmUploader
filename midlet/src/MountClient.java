import java.io.IOException;
import java.util.Vector;

/**
 * NFS MOUNT protocol v3 client — CLDC 1.1 port of the albumX10 MountClient.
 * Mounts an export path and returns its root file handle. Credentials come
 * from the ServerCfg (AUTH_SYS uid/gid/name).
 */
public class MountClient {

    private static final int MOUNT_PROGRAM = 100005;
    private static final int MOUNT_VERSION = 3;
    private static final int MOUNT_DEFAULT_PORT = 20048;

    private static final int PROC_MNT = 1;
    private static final int PROC_UMNT = 3;
    private static final int PROC_EXPORT = 5;

    private OncRpcClient mRpc;
    private int mPort;

    public MountClient(ServerCfg cfg) throws IOException {
        mPort = MOUNT_DEFAULT_PORT;
        try {
            int resolved = OncRpcClient.resolvePort(cfg.host, MOUNT_PROGRAM, MOUNT_VERSION);
            if (resolved > 0) mPort = resolved;
        } catch (IOException e) {
            // fall back to default
        }
        mRpc = new OncRpcClient();
        mRpc.setAuth(cfg.uid, cfg.gid, cfg.authName);
        mRpc.connect(cfg.host, mPort);
    }

    /** The port this client actually connected on (default or via rpcbind). */
    public int getPort() {
        return mPort;
    }

    public byte[] mount(String exportPath) throws IOException {
        XdrBuffer args = new XdrBuffer(256);
        args.writeString(exportPath);

        byte[] result = mRpc.call(MOUNT_PROGRAM, MOUNT_VERSION, PROC_MNT, args.getBytes());
        XdrBuffer reply = new XdrBuffer(result);

        int status = reply.readInt();
        if (status != 0) {
            throw new IOException("MOUNT failed with status " + status);
        }

        return reply.readOpaque();
    }

    public void unmount(String exportPath) throws IOException {
        XdrBuffer args = new XdrBuffer(256);
        args.writeString(exportPath);
        mRpc.call(MOUNT_PROGRAM, MOUNT_VERSION, PROC_UMNT, args.getBytes());
    }

    /** Returns a Vector of String export paths — used by the "Test" command. */
    public Vector exports() throws IOException {
        Vector exports = new Vector();
        byte[] result = mRpc.call(MOUNT_PROGRAM, MOUNT_VERSION, PROC_EXPORT, null);
        XdrBuffer reply = new XdrBuffer(result);

        while (reply.remaining() >= 4 && reply.readBool()) {
            String path = reply.readString();
            exports.addElement(path);
            while (reply.remaining() >= 4 && reply.readBool()) {
                reply.readString();  // skip group names
            }
        }
        return exports;
    }

    public void disconnect() {
        mRpc.disconnect();
    }
}
