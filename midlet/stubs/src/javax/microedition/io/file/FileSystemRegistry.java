package javax.microedition.io.file;

import java.util.Enumeration;

public class FileSystemRegistry {
    public static Enumeration listRoots() { return null; }
    public static boolean addFileSystemRoot(String rootName) { return false; }
    public static boolean removeFileSystemRoot(String rootName) { return false; }
}
