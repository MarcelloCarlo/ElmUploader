package javax.microedition.lcdui;

/** No-op Command for the desktop preview harness. */
public class Command {
    public static final int EXIT = 7;
    public static final int ITEM = 8;
    public static final int OK = 4;
    public static final int BACK = 2;
    public static final int CANCEL = 3;
    public static final int STOP = 6;
    public static final int SCREEN = 1;
    public static final int HELP = 5;

    public Command(String label, int type, int priority) {}
    public Command(String label, int commandType, int priority, boolean longLabel) {}
    public String getLabel() { return null; }
    public int getCommandType() { return SCREEN; }
    public int getPriority() { return 0; }
}
