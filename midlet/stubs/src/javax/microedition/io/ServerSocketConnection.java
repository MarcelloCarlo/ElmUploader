package javax.microedition.io;

public interface ServerSocketConnection extends SocketConnection {
    StreamConnection acceptAndOpen() throws java.io.IOException;
    String getLocalAddress();
    int getLocalPort();
}
