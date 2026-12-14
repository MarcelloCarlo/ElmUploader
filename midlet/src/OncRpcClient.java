import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import javax.microedition.io.Connector;
import javax.microedition.io.SocketConnection;

/**
 * ONC/RPC v2 client over TCP — CLDC 1.1 port of the albumX10 OncRpcClient.
 *
 * Differences from the Android original:
 *  - javax.microedition.io.SocketConnection instead of java.net.Socket
 *    (MIDP has no connect/read timeouts; calls block until the server
 *    answers or the connection dies)
 *  - AUTH_UNIX credentials are identical (nobody/nogroup) so the same
 *    server-side export configuration works for both phones
 */
public class OncRpcClient {

    private static final int RPC_VERSION = 2;
    private static final int MSG_TYPE_CALL = 0;
    private static final int MSG_TYPE_REPLY = 1;
    private static final int REPLY_ACCEPTED = 0;
    private static final int ACCEPT_SUCCESS = 0;
    private static final int AUTH_NULL = 0;
    private static final int AUTH_UNIX = 1;

    private SocketConnection mSocket;
    private DataInputStream mIn;
    private DataOutputStream mOut;
    private int mXid;
    private Watchdog mWatchdog;

    // AUTH_SYS credentials — NFS v3 has no username/password; the numeric
    // uid/gid plus this machine name are what the server sees.
    private int mAuthUid = 65534;
    private int mAuthGid = 65534;
    private String mAuthName = "j10i";

    // MIDP sockets have no SO_TIMEOUT, so a dead server would block a
    // read forever. The watchdog closes the socket after this much
    // inactivity, which unblocks the read with an IOException.
    private volatile long lastActivity = 0L;
    private volatile int soTimeoutMs = 30000;

    public void setAuth(int uid, int gid, String name) {
        mAuthUid = uid;
        mAuthGid = gid;
        if (name != null && name.length() > 0) {
            mAuthName = name;
        }
    }

    public void setSoTimeout(int ms) {
        soTimeoutMs = ms;
    }

    public void connect(String host, int port) throws IOException {
        Log.add("rpc: connect " + host + ":" + String.valueOf(port));
        mSocket = (SocketConnection) Connector.open("socket://" + host + ":" + port);
        mIn = new DataInputStream(mSocket.openInputStream());
        mOut = new DataOutputStream(mSocket.openOutputStream());
        mXid = (int) (System.currentTimeMillis() & 0x7FFFFFFF);
        lastActivity = System.currentTimeMillis();
        mWatchdog = new Watchdog(this);
        Thread t = new Thread(mWatchdog);
        t.start();
    }

    public boolean isConnected() {
        return mSocket != null;
    }

    public byte[] call(int program, int version, int procedure, byte[] args)
            throws IOException {
        if (mOut == null || mIn == null) {
            // watchdog closed the connection (idle timeout) — a clean
            // IOException instead of a NullPointerException on null streams
            throw new IOException("connection closed");
        }
        lastActivity = System.currentTimeMillis();
        mXid++;
        XdrBuffer callBuf = new XdrBuffer(256 + (args != null ? args.length : 0));

        callBuf.writeInt(mXid);
        callBuf.writeInt(MSG_TYPE_CALL);
        callBuf.writeInt(RPC_VERSION);
        callBuf.writeInt(program);
        callBuf.writeInt(version);
        callBuf.writeInt(procedure);

        writeAuthUnix(callBuf);
        callBuf.writeInt(AUTH_NULL);
        callBuf.writeInt(0);

        if (args != null && args.length > 0) {
            callBuf.writeOpaqueFixed(args);
        }

        byte[] callData = callBuf.getBytes();
        int fragHeader = 0x80000000 | callData.length;
        mOut.writeInt(fragHeader);
        mOut.write(callData);
        mOut.flush();

        byte[] replyData = readReply();
        lastActivity = System.currentTimeMillis();
        XdrBuffer reply = new XdrBuffer(replyData);

        int replyXid = reply.readInt();
        if (replyXid != mXid) {
            throw new IOException("RPC XID mismatch: expected " + mXid
                    + " got " + replyXid);
        }

        int msgType = reply.readInt();
        if (msgType != MSG_TYPE_REPLY) {
            throw new IOException("RPC: expected reply, got " + msgType);
        }

        int replyStatus = reply.readInt();
        if (replyStatus != REPLY_ACCEPTED) {
            int rejectReason = reply.readInt();
            throw new IOException("RPC call rejected, status=" + replyStatus
                    + " reason=" + rejectReason);
        }

        reply.readInt();
        int verifierLen = reply.readInt();
        if (verifierLen > 0) reply.skip(verifierLen);

        int acceptStatus = reply.readInt();
        if (acceptStatus != ACCEPT_SUCCESS) {
            throw new IOException("RPC accept error, status=" + acceptStatus);
        }

        int remaining = reply.remaining();
        byte[] result = new byte[remaining];
        System.arraycopy(replyData, reply.getPosition(), result, 0, remaining);
        return result;
    }

    private byte[] readReply() throws IOException {
        byte[] fullData = null;
        int totalLen = 0;
        boolean lastFragment = false;

        while (!lastFragment) {
            int header = mIn.readInt();
            lastFragment = (header & 0x80000000) != 0;
            int fragLen = header & 0x7FFFFFFF;

            byte[] fragData = new byte[fragLen];
            mIn.readFully(fragData);

            if (fullData == null) {
                fullData = fragData;
                totalLen = fragLen;
            } else {
                byte[] combined = new byte[totalLen + fragLen];
                System.arraycopy(fullData, 0, combined, 0, totalLen);
                System.arraycopy(fragData, 0, combined, totalLen, fragLen);
                fullData = combined;
                totalLen += fragLen;
            }
        }
        return fullData;
    }

    private void writeAuthUnix(XdrBuffer buf) {
        buf.writeInt(AUTH_UNIX);
        XdrBuffer authBody = new XdrBuffer(64);
        authBody.writeInt((int) (System.currentTimeMillis() / 1000));
        authBody.writeString(mAuthName);
        authBody.writeInt(mAuthUid);
        authBody.writeInt(mAuthGid);
        authBody.writeInt(0);     // no auxiliary gids
        byte[] authData = authBody.getBytes();
        buf.writeInt(authData.length);
        buf.writeOpaqueFixed(authData);
    }

    public void disconnect() {
        try {
            if (mSocket != null) mSocket.close();
        } catch (IOException e) {
            // ignore
        }
        mSocket = null;
        mIn = null;
        mOut = null;
        if (mWatchdog != null) {
            mWatchdog.stopWatchdog();   // don't leave the thread polling
            mWatchdog = null;
        }
    }

    /**
     * rpcbind GETPORT: resolve the TCP port of a program/version.
     * Returns 0 if the portmapper can't be reached (caller falls back
     * to the well-known default port, exactly like the albumX10 client).
     */
    public static int resolvePort(String host, int program, int version)
            throws IOException {
        OncRpcClient portmapper = new OncRpcClient();
        try {
            portmapper.connect(host, 111);

            XdrBuffer args = new XdrBuffer(16);
            args.writeInt(program);
            args.writeInt(version);
            args.writeInt(6);    // IPPROTO_TCP
            args.writeInt(0);    // qualifier

            byte[] result = portmapper.call(100000, 2, 3, args.getBytes());
            XdrBuffer reply = new XdrBuffer(result);
            int port = reply.readInt();
            Log.add("rpc: portmapper says program " + String.valueOf(program)
                    + " is on port " + String.valueOf(port));
            return port;
        } catch (IOException e) {
            Log.add("rpc: portmapper unreachable - " + Log.describe(e));
            throw e;
        } finally {
            portmapper.disconnect();
        }
    }

    /**
     * Closes the connection when it has been idle past the timeout —
     * the MIDP equivalent of SO_TIMEOUT, since blocking reads can't be
     * interrupted any other way.
     */
    private static class Watchdog implements Runnable {
        private OncRpcClient owner;
        private volatile boolean stopped = false;

        Watchdog(OncRpcClient owner) {
            this.owner = owner;
        }

        void stopWatchdog() {
            stopped = true;
        }

        public void run() {
            while (!stopped && owner.mSocket != null) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    return;
                }
                if (stopped || owner.mSocket == null) {
                    return;
                }
                if (System.currentTimeMillis() - owner.lastActivity
                        > owner.soTimeoutMs) {
                    Log.add("rpc: idle " + String.valueOf(owner.soTimeoutMs / 1000)
                            + "s timeout, closing socket");
                    owner.disconnect();
                    return;
                }
            }
        }
    }
}
