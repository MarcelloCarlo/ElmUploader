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
