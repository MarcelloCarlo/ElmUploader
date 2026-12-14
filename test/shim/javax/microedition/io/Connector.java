package javax.microedition.io;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/**
 * Desktop-only shim so the unmodified MIDlet NFS client sources
 * (XdrBuffer, OncRpcClient, MountClient, NfsClient) can be tested
 * against a real NFS server from the Mac. Never packaged for the phone.
 */
public class Connector {

    public static final int READ = 1;
    public static final int WRITE = 2;
    public static final int READ_WRITE = 3;

    public static Connection open(String name) throws IOException {
        if (name.startsWith("socket://")) {
            String hostPort = name.substring("socket://".length());
            int colon = hostPort.lastIndexOf(':');
            String host = hostPort.substring(0, colon);
            int port = Integer.parseInt(hostPort.substring(colon + 1));
            return new DesktopSocketConnection(new Socket(host, port));
        }
        throw new IOException("unsupported scheme: " + name);
    }

    static class DesktopSocketConnection implements SocketConnection {
        private final Socket socket;

        DesktopSocketConnection(Socket socket) {
            this.socket = socket;
        }

        public InputStream openInputStream() throws IOException {
            return socket.getInputStream();
        }

        public OutputStream openOutputStream() throws IOException {
            return socket.getOutputStream();
        }

        public void close() throws IOException {
            socket.close();
        }

        public void setSocketOption(byte option, Object value) {
        }

        public Object getSocketOption(byte option) {
            return null;
        }
    }
}
