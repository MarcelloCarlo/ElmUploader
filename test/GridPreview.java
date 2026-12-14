import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Vector;

import javax.imageio.ImageIO;

/**
 * Desktop preview harness for the ThumbGrid skin (development only —
 * never shipped to the phone).
 *
 * Compiles the REAL ThumbGrid/ThumbLoader paint code against an
 * AWT-backed lcdui shim (test/shim/lcdui-awt) and renders the grid to
 * PNG at the Elm's 240x320 screen size, so UI changes can be judged
 * before an OTA install.
 *
 * Usage:  java -cp classes GridPreview <out.png> [busy]
 *   busy = render the uploading state (progress bar + status line)
 */
public class GridPreview {

    public static void main(String[] args) throws Exception {
        boolean busy = args.length > 1 && "busy".equals(args[1]);
        String out = args.length > 0 ? args[0] : "grid-preview.png";

        // 12 fake photos, a mix of sent/selected states
        Vector paths = new Vector();
        for (int i = 0; i < 12; i++) {
            paths.addElement("file:///MemoryCard/DCIM/DSC0" + (7600 + i) + ".JPG");
        }

        ElmUploader app = new ElmUploader(paths);
        ThumbGrid grid = new ThumbGrid(app);
        grid.sizes = new int[] {240, 320};   // Elm J10i2 screen
        grid.setCount(paths.size());
        for (int i = 0; i < paths.size(); i++) {
            grid.setFile(i, i % 3 == 0);      // every 3rd already sent
        }
        grid.dataReady();
        // fake thumbnails: gradient tiles standing in for photos
        for (int i = 0; i < paths.size(); i++) {
            grid.setThumb(i, fakeThumb(i), true);
        }
        grid.setSelectedForPreview(1);
        grid.setSelectedForPreview(4);
        if (busy) {
            grid.setHeaderText("Elm Uploader", "uploading 3/12: DSC07602.JPG");
            grid.setUploadProgress(45);
        }

        BufferedImage img = new BufferedImage(240, 320,
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
        javax.microedition.lcdui.Graphics g =
                new javax.microedition.lcdui.Graphics(g2);
        grid.paint(g);
        g2.dispose();
        ImageIO.write(img, "png", new File(out));
        System.out.println("wrote " + out);
        // ThumbLoader's (parked) thread is non-daemon — exit explicitly
        System.exit(0);
    }

    private static javax.microedition.lcdui.Image fakeThumb(int i) {
        BufferedImage bi = new BufferedImage(64, 48,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D gg = bi.createGraphics();
        Color[] palette = {
            new Color(0x6FA8DC), new Color(0x93C47D), new Color(0xF6B26B),
            new Color(0xEA9999), new Color(0xB4A7D6), new Color(0x76A5AF),
        };
        gg.setColor(palette[i % palette.length]);
        gg.fillRect(0, 0, 64, 48);
        gg.setColor(new Color(0x444444));
        gg.fillRect(0, 40, 64, 8);
        gg.dispose();
        return new javax.microedition.lcdui.Image(bi);
    }
}
