package javax.microedition.io.file;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Compile-only stub for the desktop test harness. */
public interface FileConnection extends javax.microedition.io.StreamConnection {
    boolean exists();
    boolean isDirectory();
    long fileSize() throws IOException;
    long lastModified();
    long availableSize();
    long totalSize();
    java.util.Enumeration list() throws IOException;
    java.util.Enumeration list(String filter, boolean includeHidden) throws IOException;
    void create() throws IOException;
    void mkdir() throws IOException;
    void delete() throws IOException;
    void rename(String newName) throws IOException;
    void truncate(long byteOffset) throws IOException;
    InputStream openInputStream() throws IOException;
    OutputStream openOutputStream() throws IOException;
    String getPath();
    String getName();
    String getURL();
}
