package javax.microedition.lcdui;

/** No-op Displayable for the desktop preview harness. */
public class Displayable {
    public void addCommand(Command cmd) {}
    public void removeCommand(Command cmd) {}
    public void setCommandListener(CommandListener l) {}
    public String getTitle() { return null; }
    public void setTitle(String t) {}
}
