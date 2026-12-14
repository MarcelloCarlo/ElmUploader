package javax.microedition.lcdui;

import java.awt.FontMetrics;

/** AWT-backed Font for the desktop preview harness. */
public class Font {
    public static final int STYLE_PLAIN = 0;
    public static final int STYLE_BOLD = 1;
    public static final int STYLE_ITALIC = 2;
    public static final int STYLE_UNDERLINED = 4;
    public static final int SIZE_SMALL = 8;
    public static final int SIZE_MEDIUM = 0;
    public static final int SIZE_LARGE = 16;
    public static final int FACE_SYSTEM = 0;
    public static final int FACE_MONOSPACE = 32;
    public static final int FACE_PROPORTIONAL = 64;

    private final java.awt.Font awt;

    private Font(java.awt.Font awt) {
        this.awt = awt;
    }

    java.awt.Font awt() {
        return awt;
    }

    public static Font getFont(int face, int style, int size) {
        int pt = size == SIZE_SMALL ? 10 : size == SIZE_LARGE ? 16 : 12;
        int awtStyle = java.awt.Font.PLAIN;
        if ((style & STYLE_BOLD) != 0) awtStyle |= java.awt.Font.BOLD;
        if ((style & STYLE_ITALIC) != 0) awtStyle |= java.awt.Font.ITALIC;
        return new Font(new java.awt.Font("SansSerif", awtStyle, pt));
    }

    public static Font getDefaultFont() {
        return getFont(FACE_SYSTEM, STYLE_PLAIN, SIZE_MEDIUM);
    }

    public int getFace() { return FACE_SYSTEM; }
    public int getStyle() { return STYLE_PLAIN; }
    public int getSize() { return SIZE_MEDIUM; }

    private static FontMetrics metrics(java.awt.Font f) {
        return new java.awt.image.BufferedImage(1, 1,
                java.awt.image.BufferedImage.TYPE_INT_RGB)
                .createGraphics().getFontMetrics(f);
    }

    public int getHeight() {
        return metrics(awt).getHeight();
    }

    public int getBaselinePosition() {
        return metrics(awt).getAscent();
    }

    public int charWidth(char ch) {
        return stringWidth(String.valueOf(ch));
    }

    public int stringWidth(String s) {
        return metrics(awt).stringWidth(s);
    }

    public int substringWidth(String s, int off, int len) {
        return stringWidth(s.substring(off, off + len));
    }
}
