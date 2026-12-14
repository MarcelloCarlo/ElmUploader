package javax.microedition.lcdui;

import java.awt.image.BufferedImage;

/** AWT-backed Image for the desktop preview harness. */
public class Image {
    public final BufferedImage bi;

    public Image(BufferedImage bi) {
        this.bi = bi;
    }

    public static Image createImage(String name) { return null; }

    public static Image createImage(byte[] data, int off, int len) {
        try {
            java.io.ByteArrayInputStream in =
                    new java.io.ByteArrayInputStream(data, off, len);
            return new Image(javax.imageio.ImageIO.read(in));
        } catch (Exception e) {
            return null;
        }
    }

    public static Image createRGBImage(int[] rgb, int width, int height,
            boolean processAlpha) {
        BufferedImage bi = new BufferedImage(width, height,
                BufferedImage.TYPE_INT_ARGB);
        bi.setRGB(0, 0, width, height, rgb, 0, width);
        return new Image(bi);
    }

    public Graphics getGraphics() { return null; }
    public int getWidth() { return bi == null ? 0 : bi.getWidth(); }
    public int getHeight() { return bi == null ? 0 : bi.getHeight(); }

    public void getRGB(int[] rgbData, int offset, int scanlength,
            int x, int y, int width, int height) {
        if (bi == null) return;
        bi.getRGB(x, y, width, height, rgbData, offset, scanlength);
    }
}
