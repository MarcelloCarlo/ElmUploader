package javax.microedition.io.file;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Desktop shim for JSR-75 FileConnection (preview harness only): reads
 * real files from disk so the preview can show genuine EXIF thumbnails.
 */
public class FileConnection {

    private final java.io.File file;

    private FileConnection(java.io.File file) {
        this.file = file;
    }

    public static FileConnection open(String url) throws IOException {
        // file:///C:/path or file:///Unix/path
        String p = url;
        if (p.startsWith("file://")) {
            p = p.substring("file://".length());
        }
        if (p.startsWith("/")) {
            // file:///C:/... -> C:/..., file:///Unix -> /Unix
            if (p.length() > 3 && p.charAt(2) == ':') {
                p = p.substring(1);
            }
        }
        return new FileConnection(new java.io.File(p));
    }

    public long fileSize() throws IOException {
        return file.length();
    }

    public boolean exists() {
        return file.exists();
    }

    public InputStream openInputStream() throws IOException {
        return new java.io.FileInputStream(file);
    }

    public OutputStream openOutputStream() throws IOException {
        return new java.io.FileOutputStream(file);
    }

    public void close() {}
}
