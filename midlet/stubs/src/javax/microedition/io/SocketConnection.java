package javax.microedition.io;

public interface SocketConnection extends StreamConnection {
    public static final byte DELAY = 0;
    public static final byte LINGER = 1;
    public static final byte KEEPALIVE = 2;
    public static final byte RCVBUF = 3;
    public static final byte SNDBUF = 4;

    void setSocketOption(byte option, Object value);
    Object getSocketOption(byte option);
}
