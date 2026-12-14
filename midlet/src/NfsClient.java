import java.io.IOException;
import java.util.Vector;

/**
 * NFS v3 client — CLDC 1.1 port of the albumX10 NfsClient.
 * LOOKUP, MKDIR, CREATE, WRITE (unstable) + COMMIT, GETATTR, READDIR.
 * Same wire format and procedure numbers as the Android original.
 */
public class NfsClient {

    private static final int NFS_PROGRAM = 100003;
    private static final int NFS_VERSION = 3;
    private static final int NFS_DEFAULT_PORT = 2049;

    private static final int PROC_GETATTR = 1;
    private static final int PROC_LOOKUP = 3;
    private static final int PROC_READ = 6;
    private static final int PROC_WRITE = 7;
    private static final int PROC_CREATE = 8;
    private static final int PROC_MKDIR = 9;
    private static final int PROC_READDIR = 16;
    private static final int PROC_COMMIT = 21;

    private static final int WRITE_UNSTABLE = 0;

    private OncRpcClient mRpc;

    public static class NfsFileAttributes {
        public int type;
        public long size;
        public long mtime;

        public boolean isDirectory() { return type == 2; }
        public boolean isRegular() { return type == 1; }
    }

    public NfsClient(ServerCfg cfg) throws IOException {
        int port = NFS_DEFAULT_PORT;
        try {
            int resolved = OncRpcClient.resolvePort(cfg.host, NFS_PROGRAM, NFS_VERSION);
            if (resolved > 0) port = resolved;
        } catch (IOException e) {
            // fall back to default
        }
        mRpc = new OncRpcClient();
        mRpc.setAuth(cfg.uid, cfg.gid, cfg.authName);
        mRpc.connect(cfg.host, port);
    }

    public NfsFileAttributes getattr(byte[] fileHandle) throws IOException {
        XdrBuffer args = new XdrBuffer(128);
        args.writeOpaque(fileHandle);

        byte[] result = mRpc.call(NFS_PROGRAM, NFS_VERSION, PROC_GETATTR, args.getBytes());
        XdrBuffer reply = new XdrBuffer(result);

        int status = reply.readInt();
        if (status != 0) {
            throw new IOException("NFS GETATTR failed, status=" + status);
        }

        return readAttributes(reply);
    }

    public byte[] lookup(byte[] dirHandle, String name) throws IOException {
        XdrBuffer args = new XdrBuffer(256);
        args.writeOpaque(dirHandle);
        args.writeString(name);

        byte[] result = mRpc.call(NFS_PROGRAM, NFS_VERSION, PROC_LOOKUP, args.getBytes());
        XdrBuffer reply = new XdrBuffer(result);

        int status = reply.readInt();
        if (status != 0) {
            throw new IOException("NFS LOOKUP '" + name + "' failed, status=" + status);
        }

        return reply.readOpaque();
    }

    /** LOOKUP that tolerates NFSERR_NOENT (status 2) and returns null. */
    public byte[] lookupOptional(byte[] dirHandle, String name) throws IOException {
        XdrBuffer args = new XdrBuffer(256);
        args.writeOpaque(dirHandle);
        args.writeString(name);

        byte[] result = mRpc.call(NFS_PROGRAM, NFS_VERSION, PROC_LOOKUP, args.getBytes());
        XdrBuffer reply = new XdrBuffer(result);

        int status = reply.readInt();
        if (status == 2) {
            return null;
        }
        if (status != 0) {
            throw new IOException("NFS LOOKUP '" + name + "' failed, status=" + status);
        }

        return reply.readOpaque();
    }

    public int write(byte[] fileHandle, long offset, byte[] data, int count)
            throws IOException {
        XdrBuffer args = new XdrBuffer(256 + count);
        args.writeOpaque(fileHandle);
        args.writeLong(offset);
        args.writeInt(count);
        args.writeInt(WRITE_UNSTABLE);
        args.writeOpaque(data);

        byte[] result = mRpc.call(NFS_PROGRAM, NFS_VERSION, PROC_WRITE, args.getBytes());
        XdrBuffer reply = new XdrBuffer(result);

        int status = reply.readInt();
        if (status != 0) {
            throw new IOException("NFS WRITE failed, status=" + status);
        }

        if (reply.readBool()) {
            skipAttributes(reply);
        }
        return reply.readInt();  // count written
    }

    public byte[] create(byte[] dirHandle, String name) throws IOException {
        XdrBuffer args = new XdrBuffer(256);
        args.writeOpaque(dirHandle);
        args.writeString(name);
        args.writeInt(0);         // mode guard: create mode (0 = use sattr3 mode)

        args.writeBool(true);     // set mode
        args.writeInt(0x1A4);     // 0644
        args.writeBool(false);    // uid
        args.writeBool(false);    // gid
        args.writeBool(false);    // size
        args.writeBool(false);    // atime
        args.writeBool(false);    // mtime

        byte[] result = mRpc.call(NFS_PROGRAM, NFS_VERSION, PROC_CREATE, args.getBytes());
        XdrBuffer reply = new XdrBuffer(result);

        int status = reply.readInt();
        if (status != 0) {
            throw new IOException("NFS CREATE '" + name + "' failed, status=" + status);
        }

        if (!reply.readBool()) {
            throw new IOException("NFS CREATE: no file handle returned");
        }
        return reply.readOpaque();
    }

    public byte[] mkdir(byte[] dirHandle, String name) throws IOException {
        XdrBuffer args = new XdrBuffer(256);
        args.writeOpaque(dirHandle);
        args.writeString(name);

        args.writeBool(true);     // set mode
        args.writeInt(0x1ED);     // 0755
        args.writeBool(false);
        args.writeBool(false);
        args.writeBool(false);
        args.writeBool(false);
        args.writeBool(false);

        byte[] result = mRpc.call(NFS_PROGRAM, NFS_VERSION, PROC_MKDIR, args.getBytes());
        XdrBuffer reply = new XdrBuffer(result);

        int status = reply.readInt();
        if (status != 0) {
            throw new IOException("NFS MKDIR '" + name + "' failed, status=" + status);
        }

        if (!reply.readBool()) {
            throw new IOException("NFS MKDIR: no file handle returned");
        }
        return reply.readOpaque();
    }

    public void commit(byte[] fileHandle) throws IOException {
        XdrBuffer args = new XdrBuffer(128);
        args.writeOpaque(fileHandle);
        args.writeLong(0);
        args.writeInt(0);

        byte[] result = mRpc.call(NFS_PROGRAM, NFS_VERSION, PROC_COMMIT, args.getBytes());
        XdrBuffer reply = new XdrBuffer(result);

        int status = reply.readInt();
        if (status != 0) {
            throw new IOException("NFS COMMIT failed, status=" + status);
        }
    }

    public void disconnect() {
        mRpc.disconnect();
    }

    private NfsFileAttributes readAttributes(XdrBuffer buf) {
        NfsFileAttributes attrs = new NfsFileAttributes();
        attrs.type = buf.readInt();   // ftype3
        buf.readInt();                // mode
        buf.readInt();                // nlink
        buf.readInt();                // uid
        buf.readInt();                // gid
        attrs.size = buf.readLong();  // size
        buf.readLong();               // used
        buf.readLong();               // rdev specdata1
        buf.readLong();               // rdev specdata2
        buf.readLong();               // fsid
        buf.readLong();               // fileid
        attrs.mtime = buf.readInt();  // mtime seconds
        buf.readInt();                // mtime nseconds
        buf.readLong();               // ctime (seconds + nseconds)
        return attrs;
    }

    private void skipAttributes(XdrBuffer buf) {
        buf.skip(84);
    }
}
