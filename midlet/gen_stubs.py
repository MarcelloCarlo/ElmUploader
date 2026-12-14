#!/usr/bin/env python3
"""
gen_stubs.py — generate a compile-only MIDP 2.0 / CLDC 1.1 / JSR-75 stub
tree, then leave it for build.sh to compile into stubs/midp-stubs.jar.

These classes are NEVER packaged into the MIDlet jar. They exist so a
modern JDK can type-check the MIDlet source; the phone supplies the real
implementations at runtime.

Only the API surface ElmUploader.java actually uses is stubbed.
"""

import os
import sys

STUBS = {
"javax/microedition/midlet/MIDlet.java": """
package javax.microedition.midlet;

public abstract class MIDlet {
    protected MIDlet() {}
    protected abstract void startApp() throws MIDletStateChangeException;
    protected abstract void pauseApp();
    protected abstract void destroyApp(boolean unconditional)
            throws MIDletStateChangeException;
    public final String getAppProperty(String key) { return null; }
    public final void notifyDestroyed() {}
    public final void notifyPaused() {}
    public final void resumeRequest() {}
}
""",

"javax/microedition/midlet/MIDletStateChangeException.java": """
package javax.microedition.midlet;

public class MIDletStateChangeException extends Exception {
    public MIDletStateChangeException() {}
    public MIDletStateChangeException(String s) { super(s); }
}
""",

"javax/microedition/lcdui/Image.java": """
package javax.microedition.lcdui;

public class Image {
    public static Image createImage(String name) { return null; }
    public static Image createImage(byte[] imageData, int imageOffset,
            int imageLength) { return null; }
    public static Image createRGBImage(int[] rgb, int width, int height,
            boolean processAlpha) { return null; }
    public Graphics getGraphics() { return null; }
    public int getWidth() { return 0; }
    public int getHeight() { return 0; }
    public void getRGB(int[] rgbData, int offset, int scanlength,
            int x, int y, int width, int height) {}
}
""",

"javax/microedition/lcdui/Graphics.java": """
package javax.microedition.lcdui;

public class Graphics {
    public static final int HCENTER = 1;
    public static final int VCENTER = 2;
    public static final int LEFT = 4;
    public static final int RIGHT = 8;
    public static final int BOTTOM = 32;
    public static final int TOP = 16;
    public static final int BASELINE = 64;
    public static final int SOLID = 0;
    public static final int DOTTED = 1;

    public void translate(int x, int y) {}
    public int getTranslateX() { return 0; }
    public int getTranslateY() { return 0; }
    public void clipRect(int x, int y, int width, int height) {}
    public int getClipX() { return 0; }
    public int getClipY() { return 0; }
    public int getClipWidth() { return 0; }
    public int getClipHeight() { return 0; }
    public void setClip(int x, int y, int width, int height) {}
    public void setColor(int RGB) {}
    public int getColor() { return 0; }
    public void setColor(int red, int green, int blue) {}
    public void setGrayScale(int value) {}
    public void setFont(Font font) {}
    public Font getFont() { return null; }
    public void drawString(String str, int x, int y, int anchor) {}
    public void drawSubstring(String str, int offset, int len, int x, int y, int anchor) {}
    public void drawImage(Image img, int x, int y, int anchor) {}
    public void drawLine(int x1, int y1, int x2, int y2) {}
    public void fillRect(int x, int y, int width, int height) {}
    public void drawRect(int x, int y, int width, int height) {}
    public void drawRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {}
    public void fillRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {}
    public void drawArc(int x, int y, int width, int height, int startAngle, int arcAngle) {}
    public void fillArc(int x, int y, int width, int height, int startAngle, int arcAngle) {}
}
""",

"javax/microedition/lcdui/Font.java": """
package javax.microedition.lcdui;

public class Font {
    public static final int STYLE_PLAIN = 0;
    public static final int STYLE_BOLD = 1;
    public static final int STYLE_ITALIC = 2;
    public static final int STYLE_UNDERLINED = 4;
    public static final int SIZE_SMALL = 8;
    public static final int SIZE_MEDIUM = 0;
    public static final int SIZE_LARGE = 16;
    public static final int FACE_SYSTEM = 0;
    public static final int FACE_MONOSPACE = 32;
    public static final int FACE_PROPORTIONAL = 64;

    public static Font getFont(int face, int style, int size) { return null; }
    public static Font getDefaultFont() { return null; }
    public int getFace() { return 0; }
    public int getStyle() { return 0; }
    public int getSize() { return 0; }
    public int getHeight() { return 0; }
    public int getBaselinePosition() { return 0; }
    public int charWidth(char ch) { return 0; }
    public int stringWidth(String str) { return 0; }
    public int substringWidth(String str, int offset, int len) { return 0; }
}
""",

"javax/microedition/lcdui/Canvas.java": """
package javax.microedition.lcdui;

public abstract class Canvas extends Displayable {
    public static final int UP = 1;
    public static final int DOWN = 6;
    public static final int LEFT = 2;
    public static final int RIGHT = 5;
    public static final int FIRE = 8;
    public static final int GAME_A = 9;
    public static final int GAME_B = 10;
    public static final int GAME_C = 11;
    public static final int GAME_D = 12;
    public static final int KEY_NUM0 = 48;
    public static final int KEY_NUM1 = 49;
    public static final int KEY_NUM2 = 50;
    public static final int KEY_NUM3 = 51;
    public static final int KEY_NUM4 = 52;
    public static final int KEY_NUM5 = 53;
    public static final int KEY_NUM6 = 54;
    public static final int KEY_NUM7 = 55;
    public static final int KEY_NUM8 = 56;
    public static final int KEY_NUM9 = 57;
    public static final int KEY_STAR = 42;
    public static final int KEY_POUND = 35;

    protected Canvas() {}
    public int getWidth() { return 0; }
    public int getHeight() { return 0; }
    protected abstract void paint(Graphics g);
    public void repaint() {}
    public void repaint(int x, int y, int width, int height) {}
    public void serviceRepaints() {}
    protected void keyPressed(int keyCode) {}
    protected void keyRepeated(int keyCode) {}
    protected void keyReleased(int keyCode) {}
    protected void showNotify() {}
    protected void hideNotify() {}
    protected void sizeChanged(int w, int h) {}
    public void setFullScreenMode(boolean mode) {}
    public int getGameAction(int keyCode) { return 0; }
    public int getKeyCode(int gameAction) { return 0; }
    public boolean hasRepeatEvents() { return false; }
}
""",

"javax/microedition/lcdui/Displayable.java": """
package javax.microedition.lcdui;

public class Displayable {
    public void addCommand(Command cmd) {}
    public void removeCommand(Command cmd) {}
    public void setCommandListener(CommandListener l) {}
    public void setTitle(String title) {}
    public String getTitle() { return null; }
}
""",

"javax/microedition/lcdui/Display.java": """
package javax.microedition.lcdui;

public class Display {
    public static Display getDisplay(javax.microedition.midlet.MIDlet m) { return null; }
    public void setCurrent(Displayable d) {}
    public void setCurrent(Alert alert, Displayable d) {}
    public Displayable getCurrent() { return null; }
    public void callSerially(Runnable r) {}
    public boolean isShown(Displayable d) { return false; }
}
""",

"javax/microedition/lcdui/Command.java": """
package javax.microedition.lcdui;

public class Command {
    public static final int SCREEN = 1;
    public static final int BACK = 2;
    public static final int CANCEL = 3;
    public static final int OK = 4;
    public static final int HELP = 5;
    public static final int STOP = 6;
    public static final int EXIT = 7;
    public static final int ITEM = 8;

    public Command(String label, int commandType, int priority) {}
    public String getLabel() { return null; }
    public int getCommandType() { return 0; }
    public int getPriority() { return 0; }
}
""",

"javax/microedition/lcdui/CommandListener.java": """
package javax.microedition.lcdui;

public interface CommandListener {
    void commandAction(Command c, Displayable d);
}
""",

"javax/microedition/lcdui/Screen.java": """
package javax.microedition.lcdui;

public abstract class Screen extends Displayable {
}
""",

"javax/microedition/lcdui/List.java": """
package javax.microedition.lcdui;

public class List extends Screen {
    public static final int IMPLICIT = 0;
    public static final int EXCLUSIVE = 1;
    public static final int MULTIPLE = 2;

    public List(String title, int listType) {}
    public List(String title, int listType, String[] elements, Image[] images) {}
    public int append(String element, Image image) { return 0; }
    public void delete(int index) {}
    public void deleteAll() {}
    public int size() { return 0; }
    public String getString(int index) { return null; }
    public boolean isSelected(int index) { return false; }
    public int getSelectedFlags(boolean[] selected) { return 0; }
    public void setSelectedIndex(int index, boolean selected) {}
    public void setSelectedFlags(boolean[] selected) {}
}
""",

"javax/microedition/lcdui/Item.java": """
package javax.microedition.lcdui;

public class Item {
    public void setLabel(String label) {}
    public String getLabel() { return null; }
}
""",

"javax/microedition/lcdui/StringItem.java": """
package javax.microedition.lcdui;

public class StringItem extends Item {
    public StringItem(String label, String text) {}
    public String getText() { return null; }
    public void setText(String text) {}
}
""",

"javax/microedition/lcdui/TextField.java": """
package javax.microedition.lcdui;

public class TextField extends Item {
    public static final int ANY = 0;
    public static final int EMAILADDR = 1;
    public static final int NUMERIC = 2;
    public static final int PHONENUMBER = 3;
    public static final int URL = 4;
    public static final int DECIMAL = 5;
    public static final int PASSWORD = 0x10000;
    public static final int UNEDITABLE = 0x20000;
    public static final int SENSITIVE = 0x40000;
    public static final int NON_PREDICTIVE = 0x80000;
    public static final int INITIAL_CAPS_WORD = 0x100000;
    public static final int INITIAL_CAPS_SENTENCE = 0x200000;

    public TextField(String label, String text, int maxSize, int constraints) {}
    public String getString() { return null; }
    public void setString(String text) {}
    public int size() { return 0; }
    public int getMaxSize() { return 0; }
    public void setMaxSize(int maxSize) {}
    public int getConstraints() { return 0; }
}
""",

"javax/microedition/lcdui/Gauge.java": """
package javax.microedition.lcdui;

public class Gauge extends Item {
    public static final int INDEFINITE = -1;
    public static final int CONTINUOUS_IDLE = 0;
    public static final int INCREMENTAL_IDLE = 1;
    public static final int CONTINUOUS_RUNNING = 2;
    public static final int INCREMENTAL_UPDATING = 3;

    public Gauge(String label, boolean interactive, int maxValue, int initialValue) {}
    public void setValue(int value) {}
    public int getValue() { return 0; }
    public void setMaxValue(int maxValue) {}
    public int getMaxValue() { return 0; }
    public boolean isInteractive() { return false; }
}
""",

"javax/microedition/lcdui/Choice.java": """
package javax.microedition.lcdui;

public interface Choice {
    public static final int EXCLUSIVE = 1;
    public static final int MULTIPLE = 2;
    public static final int IMPLICIT = 3;
    public static final int POPUP = 4;

    int append(String stringPart, Image imagePart);
    void delete(int elementNum);
    boolean isSelected(int elementNum);
    int getSelectedIndex();
    int getSelectedFlags(boolean[] selectedArray);
    void setSelectedIndex(int elementNum, boolean selected);
    void setSelectedFlags(boolean[] selectedArray);
    int size();
    String getString(int elementNum);
}
""",

"javax/microedition/lcdui/ChoiceGroup.java": """
package javax.microedition.lcdui;

public class ChoiceGroup extends Item implements Choice {
    public ChoiceGroup(String label, int choiceType) {}
    public ChoiceGroup(String label, int choiceType, String[] stringElements, Image[] imageElements) {}
    public int append(String stringPart, Image imagePart) { return 0; }
    public void delete(int elementNum) {}
    public boolean isSelected(int elementNum) { return false; }
    public int getSelectedIndex() { return 0; }
    public int getSelectedFlags(boolean[] selectedArray) { return 0; }
    public void setSelectedIndex(int elementNum, boolean selected) {}
    public void setSelectedFlags(boolean[] selectedArray) {}
    public int size() { return 0; }
    public String getString(int elementNum) { return null; }
}
""",

"javax/microedition/lcdui/Form.java": """
package javax.microedition.lcdui;

public class Form extends Screen {
    public Form(String title) {}
    public int append(Item item) { return 0; }
    public int append(String str) { return 0; }
    public void delete(int itemNum) {}
    public void deleteAll() {}
    public void set(int itemNum, Item item) {}
    public int size() { return 0; }
}
""",

"javax/microedition/lcdui/Alert.java": """
package javax.microedition.lcdui;

public class Alert extends Screen {
    public static final int FOREVER = -2;

    public Alert(String title) {}
    public Alert(String title, String alertText, Image alertImage, AlertType alertType) {}
    public void setString(String text) {}
    public String getString() { return null; }
    public void setType(AlertType type) {}
    public AlertType getType() { return null; }
    public void setTimeout(int time) {}
    public int getTimeout() { return 0; }
    public void setIndicator(Gauge gauge) {}
    public Gauge getIndicator() { return null; }
}
""",

"javax/microedition/lcdui/AlertType.java": """
package javax.microedition.lcdui;

public class AlertType {
    public static final AlertType ALARM = new AlertType();
    public static final AlertType CONFIRMATION = new AlertType();
    public static final AlertType ERROR = new AlertType();
    public static final AlertType INFO = new AlertType();
    public static final AlertType WARNING = new AlertType();
    public static final AlertType QUESTION = new AlertType();

    protected AlertType() {}
    public void playSound(Display display) {}
}
""",

"javax/microedition/io/Connection.java": """
package javax.microedition.io;

import java.io.IOException;

public interface Connection {
    void close() throws IOException;
}
""",

"javax/microedition/io/Connector.java": """
package javax.microedition.io;

import java.io.IOException;

public class Connector {
    public static final int READ = 1;
    public static final int WRITE = 2;
    public static final int READ_WRITE = 3;

    public static Connection open(String name) throws IOException { return null; }
    public static Connection open(String name, int mode) throws IOException { return null; }
}
""",

"javax/microedition/io/StreamConnection.java": """
package javax.microedition.io;

public interface StreamConnection extends InputConnection, OutputConnection {
}
""",

"javax/microedition/io/SocketConnection.java": """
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
""",

"javax/microedition/io/ServerSocketConnection.java": """
package javax.microedition.io;

public interface ServerSocketConnection extends SocketConnection {
    StreamConnection acceptAndOpen() throws java.io.IOException;
    String getLocalAddress();
    int getLocalPort();
}
""",

"javax/microedition/io/InputConnection.java": """
package javax.microedition.io;

import java.io.InputStream;

public interface InputConnection extends Connection {
    InputStream openInputStream();
}
""",

"javax/microedition/io/OutputConnection.java": """
package javax.microedition.io;

import java.io.OutputStream;

public interface OutputConnection extends Connection {
    OutputStream openOutputStream();
}
""",

"javax/microedition/io/HttpConnection.java": """
package javax.microedition.io;

import java.io.IOException;

public interface HttpConnection extends InputConnection, OutputConnection {
    public static final String GET = "GET";
    public static final String POST = "POST";
    public static final String HEAD = "HEAD";
    public static final int HTTP_OK = 200;
    public static final int HTTP_CREATED = 201;
    public static final int HTTP_ACCEPTED = 202;
    public static final int HTTP_NO_CONTENT = 204;
    public static final int HTTP_BAD_REQUEST = 400;
    public static final int HTTP_UNAUTHORIZED = 401;
    public static final int HTTP_FORBIDDEN = 403;
    public static final int HTTP_NOT_FOUND = 404;
    public static final int HTTP_INTERNAL_ERROR = 500;

    String getURL();
    String getRequestMethod();
    void setRequestMethod(String method);
    String getRequestProperty(String key);
    void setRequestProperty(String key, String value) throws IOException;
    int getResponseCode() throws IOException;
    String getResponseMessage() throws IOException;
}
""",

"javax/microedition/io/file/FileConnection.java": """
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
""",

"javax/microedition/io/file/FileSystemRegistry.java": """
package javax.microedition.io.file;

import java.util.Enumeration;

public class FileSystemRegistry {
    public static Enumeration listRoots() { return null; }
    public static boolean addFileSystemRoot(String rootName) { return false; }
    public static boolean removeFileSystemRoot(String rootName) { return false; }
}
""",

"javax/microedition/io/PushRegistry.java": """
package javax.microedition.io;

import java.io.IOException;

public class PushRegistry {
    public static void registerConnection(String connection, String midlet,
            String filter) throws ClassNotFoundException, IOException {
    }
    public static boolean unregisterConnection(String connection) { return false; }
    public static String[] listConnections(boolean available) { return null; }
    public static String getMIDlet(String connection) { return null; }
    public static String getFilter(String connection) { return null; }
    public static void registerAlarm(String midlet, long time)
            throws ClassNotFoundException, ConnectionNotFoundException {
    }
}
""",

"javax/microedition/io/ConnectionNotFoundException.java": """
package javax.microedition.io;

import java.io.IOException;

public class ConnectionNotFoundException extends IOException {
    public ConnectionNotFoundException() {}
    public ConnectionNotFoundException(String detail) { super(detail); }
}
""",

"javax/microedition/rms/RecordStoreException.java": """
package javax.microedition.rms;

public class RecordStoreException extends Exception {
    public RecordStoreException() {}
    public RecordStoreException(String message) { super(message); }
}
""",

"javax/microedition/rms/RecordStore.java": """
package javax.microedition.rms;

public class RecordStore {
    public static RecordStore openRecordStore(String recordStoreName,
            boolean createIfNecessary) throws RecordStoreException {
        return null;
    }
    public int addRecord(byte[] data, int offset, int numBytes)
            throws RecordStoreException {
        return 0;
    }
    public byte[] getRecord(int recordId) throws RecordStoreException {
        return null;
    }
    public void setRecord(int recordId, byte[] newData, int offset, int numBytes)
            throws RecordStoreException {
    }
    public int getNumRecords() throws RecordStoreException {
        return 0;
    }
    public void closeRecordStore() throws RecordStoreException {
    }
    public void deleteRecord(int recordId) throws RecordStoreException {
    }
    public RecordEnumeration enumerateRecords(RecordFilter filter,
            RecordComparator comparator, boolean keepUpdated)
            throws RecordStoreException {
        return null;
    }
}
""",

"javax/microedition/rms/RecordEnumeration.java": """
package javax.microedition.rms;

public interface RecordEnumeration {
    boolean hasNextElement();
    boolean hasPreviousElement();
    int nextRecordId();
    int previousRecordId();
    byte[] nextRecord() throws RecordStoreException;
    byte[] previousRecord() throws RecordStoreException;
    int numRecords();
    void rebuild();
    void reset();
    void destroy();
    void keepUpdated(boolean keepUpdated);
}
""",

"javax/microedition/rms/RecordFilter.java": """
package javax.microedition.rms;

public interface RecordFilter {
    boolean matches(byte[] candidate);
}
""",

"javax/microedition/rms/RecordComparator.java": """
package javax.microedition.rms;

public interface RecordComparator {
    int compare(byte[] rec1, byte[] rec2);
}
""",
}


def main(outdir):
    count = 0
    for rel, body in STUBS.items():
        path = os.path.join(outdir, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(body.lstrip())
        count += 1
    print("wrote %d stub files under %s" % (count, outdir))


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "stubs/src")
