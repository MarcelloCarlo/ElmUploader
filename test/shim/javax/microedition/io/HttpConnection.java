package javax.microedition.io;

/** Compile-only stub for the desktop test harness. */
public interface HttpConnection extends StreamConnection {
    String GET = "GET";
    String POST = "POST";
    String HEAD = "HEAD";
    int HTTP_OK = 200;
    int getResponseCode() throws java.io.IOException;
    String getResponseMessage() throws java.io.IOException;
    void setRequestMethod(String method) throws java.io.IOException;
    void setRequestProperty(String key, String value) throws java.io.IOException;
    String getHeaderField(String name) throws java.io.IOException;
    long getLength() throws java.io.IOException;
    String getType();
    String getEncoding();
}
