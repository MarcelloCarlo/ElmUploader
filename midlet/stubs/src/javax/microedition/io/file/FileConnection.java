package javax.microedition.io.file;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;

public interface FileConnection extends javax.microedition.io.Connection {
    boolean exists();
    boolean isDirectory();
    long fileSize() throws IOException;
    long directorySize(boolean includeSubdirs) throws IOException;
    Enumeration list() throws IOException;
    Enumeration list(String filter, boolean includeHidden) throws IOException;
    long lastModified() throws IOException;
    InputStream openInputStream() throws IOException;
    OutputStream openOutputStream() throws IOException;
    void create() throws IOException;
    void mkdir() throws IOException;
    void delete() throws IOException;
    String fileName();
    String getPath();
    String getURL();
}
