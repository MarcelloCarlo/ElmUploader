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
