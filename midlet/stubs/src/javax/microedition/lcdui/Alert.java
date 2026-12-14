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
