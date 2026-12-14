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
