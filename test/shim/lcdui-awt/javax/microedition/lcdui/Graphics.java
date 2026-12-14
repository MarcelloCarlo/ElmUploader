package javax.microedition.lcdui;

import java.awt.BasicStroke;
import java.awt.Graphics2D;

/** AWT-backed Graphics for the desktop preview harness. */
public class Graphics {
    public static final int HCENTER = 1;
    public static final int VCENTER = 2;
    public static final int LEFT = 4;
    public static final int RIGHT = 8;
    public static final int BOTTOM = 32;
    public static final int TOP = 16;
    public static final int BASELINE = 64;
    public static final int SOLID = 0;
    public static final int DOTTED = 1;

    private final Graphics2D g;
    private int tx, ty;
    private Font font = Font.getDefaultFont();

    public Graphics(Graphics2D g) {
        this.g = g;
    }

    private int ax(int x) { return x + tx; }
    private int ay(int y) { return y + ty; }

    public void translate(int x, int y) { tx += x; ty += y; }
    public int getTranslateX() { return tx; }
    public int getTranslateY() { return ty; }

    public void setColor(int rgb) {
        g.setColor(new java.awt.Color(rgb & 0xFFFFFF));
    }

    public int getColor() {
        return g.getColor().getRGB() & 0xFFFFFF;
    }

    public void setColor(int r, int gr, int b) {
        g.setColor(new java.awt.Color(r, gr, b));
    }

    public void setGrayScale(int v) { g.setColor(new java.awt.Color(v, v, v)); }

    public void setFont(Font f) { font = f; }
    public Font getFont() { return font; }

    public void drawString(String s, int x, int y, int anchor) {
        // MIDP: text anchors may not use VCENTER — strict KVMs throw
        // IllegalArgumentException. Mirror that here so the preview
        // harness catches the bug before the phone does.
        if ((anchor & VCENTER) != 0) {
            throw new IllegalArgumentException(
                    "VCENTER not allowed for drawString");
        }
        java.awt.Font af = font.awt();
        g.setFont(af);
        java.awt.FontMetrics fm = g.getFontMetrics(af);
        int w = fm.stringWidth(s);
        int h = fm.getHeight();
        int dx = ax(x);
        int dy = ay(y);
        if ((anchor & HCENTER) != 0) dx -= w / 2;
        if ((anchor & RIGHT) != 0) dx -= w;
        if ((anchor & VCENTER) != 0) dy -= h / 2;
        if ((anchor & BOTTOM) != 0) dy -= h;
        g.drawString(s, dx, dy + fm.getAscent());
    }

    public void drawSubstring(String s, int off, int len, int x, int y,
            int anchor) {
        drawString(s.substring(off, off + len), x, y, anchor);
    }

    public void drawImage(Image img, int x, int y, int anchor) {
        if (img == null || img.bi == null) return;
        int w = img.bi.getWidth();
        int h = img.bi.getHeight();
        int dx = ax(x);
        int dy = ay(y);
        if ((anchor & HCENTER) != 0) dx -= w / 2;
        if ((anchor & RIGHT) != 0) dx -= w;
        if ((anchor & VCENTER) != 0) dy -= h / 2;
        if ((anchor & BOTTOM) != 0) dy -= h;
        g.drawImage(img.bi, dx, dy, null);
    }

    public void drawLine(int x1, int y1, int x2, int y2) {
        g.setStroke(new BasicStroke(1f));
        g.drawLine(ax(x1), ay(y1), ax(x2), ay(y2));
    }

    public void fillRect(int x, int y, int w, int h) {
        g.fillRect(ax(x), ay(y), w, h);
    }

    public void drawRect(int x, int y, int w, int h) {
        g.drawRect(ax(x), ay(y), w, h);
    }

    public void drawRoundRect(int x, int y, int w, int h, int aw, int ah) {
        g.drawRoundRect(ax(x), ay(y), w, h, aw, ah);
    }

    public void fillRoundRect(int x, int y, int w, int h, int aw, int ah) {
        g.fillRoundRect(ax(x), ay(y), w, h, aw, ah);
    }

    public void drawArc(int x, int y, int w, int h, int sa, int aa) {
        g.drawArc(ax(x), ay(y), w, h, sa, aa);
    }

    public void fillArc(int x, int y, int w, int h, int sa, int aa) {
        g.fillArc(ax(x), ay(y), w, h, sa, aa);
    }

    public void clipRect(int x, int y, int w, int h) {}
    public int getClipX() { return 0; }
    public int getClipY() { return 0; }
    public int getClipWidth() { return 0; }
    public int getClipHeight() { return 0; }
    public void setClip(int x, int y, int w, int h) {}
}
