package javax.microedition.lcdui;

/** AWT-backed Canvas for the desktop preview harness. */
public abstract class Canvas {
    public static final int UP = -1;
    public static final int DOWN = -2;
    public static final int LEFT = -3;
    public static final int RIGHT = -4;
    public static final int FIRE = -5;
    public static final int GAME_A = -9;
    public static final int GAME_B = -10;
    public static final int GAME_C = -11;
    public static final int GAME_D = -12;
    public static final int KEY_STAR = 42;
    public static final int KEY_POUND = 35;

    protected int width = 240;
    protected int height = 320;

    protected Canvas() {}

    public int getWidth() { return width; }
    public int getHeight() { return height; }

    protected abstract void paint(Graphics g);

    public void repaint() {}
    public void serviceRepaints() {}

    public int getGameAction(int keyCode) {
        return keyCode;
    }

    protected void keyPressed(int keyCode) {}
    protected void keyRepeated(int keyCode) {}
    protected void keyReleased(int keyCode) {}

    public void addCommand(javax.microedition.lcdui.Command cmd) {}
    public void setCommandListener(CommandListener l) {}
    public void setFullScreenMode(boolean on) {}
}
