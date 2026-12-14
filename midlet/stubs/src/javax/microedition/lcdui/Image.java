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
