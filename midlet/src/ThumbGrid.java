import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/**
 * Thumbnail grid — the J2ME counterpart of albumX10's gallery grid.
 *
 * lcdui has no grid component, so this is a custom Canvas: 3 columns of
 * cells (photo thumbnail, name, date+size, green dot when already on the
 * server, border highlight for the focused cell). Thumbnails come from
 * the EXIF-embedded JPEG previews, loaded on demand by ThumbLoader.
 *
 * Navigation: joystick/arrows move focus, FIRE/OK marks a file for
 * upload, * and # page up/down. With nothing marked, Upload sends
 * everything unsent (same rule as albumX10).
 *
 * Visuals: glossy 2009/2010-era Java ME skin — banded-fill gradients
 * (MIDP has no gradient primitive), rounded cards with drop shadows, a
 * glossy header with an upload progress bar, amber tags for marked
 * files and a green orb for sent ones.
 */
public class ThumbGrid extends Canvas {

    static final int STATE_MISSING = 0;
    static final int STATE_OK = 1;
    static final int STATE_FAILED = 2;

    // ---- glossy 2009/2010-era palette ----
    private static final int HDR_TOP = 0x2F72B8;
    private static final int HDR_BOT = 0x16457E;
    private static final int HDR_GLOSS = 0x5E96D3;
    private static final int HDR_EDGE = 0x0D2B4F;
    private static final int BODY_BG = 0xEDF1F6;
    private static final int CARD_SHADOW = 0xC5CCD9;
    private static final int CARD_BG = 0xFFFFFF;
    private static final int CARD_EDGE = 0xD4DBE5;
    private static final int FOCUS_TOP = 0x5B9BD5;
    private static final int FOCUS_BOT = 0x2E6FB7;
    private static final int FOCUS_GLOSS = 0x8FBCE8;
    private static final int SEL_TOP = 0xFFB75E;
    private static final int SEL_BOT = 0xE67E00;
    private static final int SENT_GREEN = 0x2E9E2E;
    private static final int SENT_DARK = 0x1D6B1D;
    private static final int TEXT_DARK = 0x333333;
    private static final int BAR_TRACK = 0x0E355F;
    private static final int BAR_TOP = 0x7CC0FF;
    private static final int BAR_BOT = 0x2E7FD1;

    private ElmUploader app;
    private ThumbLoader loader;

    /** Preview harness only (GridPreview): fixed screen size + a stub
     *  app. Null app = no loader thread, no file access. */
    int[] sizes = null;

    // No names[] array — one String per file was the biggest per-file
    // heap cost. Names are derived from the path at paint time.
    private boolean[] sent;
    private boolean[] selected;
    private int[] state;
    private Image[] thumbs;

    private int count = 0;
    private int focus = 0;
    private int topRow = 0;
    private boolean dataReady = false;
    private String headerText = "Elm Uploader";
    private String statusText = "";
    private int uploadPercent = -1;   // -1 = no bar (idle)

    private Font titleFont;   // bold medium — header title
    private Font miniFont;    // bold small — logo tile, percent
    private Font smallFont;   // plain small — status line
    private Font labelFont;   // plain small — file names

    private int cols = 3;
    private int cellW = 80;
    private int cellH = 96;
    private int thumbBox = 64;
    private int headerH = 28;
    private int rowsVis = 3;

    private int lastReqStart = -1;
    private int lastReqEnd = -1;

    public ThumbGrid(ElmUploader app) {
        this.app = app;
        this.loader = new ThumbLoader(this);
        initFonts();
    }

    private void initFonts() {
        titleFont = skinFont(Font.STYLE_BOLD, Font.SIZE_MEDIUM);
        miniFont = skinFont(Font.STYLE_BOLD, Font.SIZE_SMALL);
        smallFont = skinFont(Font.STYLE_PLAIN, Font.SIZE_SMALL);
        labelFont = smallFont;
    }

    // ------------------------------------------------------------------
    // Data model
    // ------------------------------------------------------------------

    void setCount(int n) {
        if (n < 0) {
            n = 0;
        }
        count = n;
        focus = 0;
        topRow = 0;
        dataReady = false;
        lastReqStart = -1;
        lastReqEnd = -1;
        sent = new boolean[n];
        selected = new boolean[n];
        state = new int[n];
        thumbs = new Image[n];
        loader.reset();
        repaint();
    }

    void setFile(int i, boolean isSent) {
        if (i < 0 || i >= count) return;
        sent[i] = isSent;
        selected[i] = false;
        state[i] = STATE_MISSING;
        thumbs[i] = null;
    }

    void dataReady() {
        dataReady = true;
        repaint();
    }

    /** After an upload: refresh which cells show the green dot. */
    void refreshSent(boolean[] sentFlags) {
        for (int i = 0; i < count; i++) {
            sent[i] = sentFlags[i];
        }
        repaint();
    }

    void clearSelection() {
        for (int i = 0; i < count; i++) {
            selected[i] = false;
        }
        repaint();
    }

    boolean hasSelection() {
        for (int i = 0; i < count; i++) {
            if (selected[i]) return true;
        }
        return false;
    }

    boolean isSelected(int i) {
        return i >= 0 && i < count && selected[i];
    }

    int[] getSelectedIndices() {
        int n = 0;
        for (int i = 0; i < count; i++) {
            if (selected[i]) n++;
        }
        int[] out = new int[n];
        int k = 0;
        for (int i = 0; i < count; i++) {
            if (selected[i]) {
                out[k] = i;
                k++;
            }
        }
        return out;
    }

    int getFocusIndex() {
        return focus;
    }

    void setHeaderText(String title, String status) {
        headerText = title;
        statusText = (status != null) ? status : "";
        if (statusText.length() == 0) {
            uploadPercent = -1;   // idle header — hide the progress bar
        }
        repaint();
    }

    /** Upload percent for the header progress bar (0..100, -1 hides). */
    void setUploadProgress(int pct) {
        if (pct < 0) pct = -1;
        if (pct > 100) pct = 100;
        if (pct == uploadPercent) return;
        uploadPercent = pct;
        repaint();
    }

    /** Stops the loader thread (called from destroyApp). */
    void shutdown() {
        loader.stop();
    }

    boolean isDataReady() {
        return dataReady;
    }

    /** True while a scan/upload worker holds the app — the thumbnail
     *  loader pauses then, to avoid racing the file-read permission
     *  system (two concurrent content reads crash this KVM). */
    boolean isAppBusy() {
        return app.isBusy();
    }

    /** Drops all cached thumbnails to free heap (memory guard). */
    void evictThumbs() {
        for (int i = 0; i < count; i++) {
            if (state[i] != ThumbGrid.STATE_MISSING) {
                state[i] = STATE_MISSING;
                thumbs[i] = null;
            }
        }
        lastReqStart = -1;
        lastReqEnd = -1;
    }

    String getPath(int i) {
        return (String) app.getPaths().elementAt(i);
    }

    int getThumbBox() {
        return thumbBox;
    }

    int getThumbState(int i) {
        if (i < 0 || i >= count) return STATE_FAILED;
        return state[i];
    }

    void setThumb(int i, Image img, boolean ok) {
        if (i < 0 || i >= count) return;
        thumbs[i] = img;
        state[i] = ok ? STATE_OK : STATE_FAILED;
    }

    void repaintCell(int i) {
        repaint();   // whole-screen repaint is cheap on 240x320
    }

    // ------------------------------------------------------------------
    // Layout
    // ------------------------------------------------------------------

    /** Preview harness: fixed screen size instead of the real display. */
    public int getWidth() {
        if (sizes != null) return sizes[0];
        return super.getWidth();
    }

    public int getHeight() {
        if (sizes != null) return sizes[1];
        return super.getHeight();
    }

    /** Preview harness: mark a cell without going through keyPressed. */
    void setSelectedForPreview(int i) {
        if (i >= 0 && i < count) {
            selected[i] = true;
        }
    }

    private void layout() {
        int w = getWidth();
        int h = getHeight();
        cols = w / 80;
        if (cols < 1) cols = 1;
        if (cols > 4) cols = 4;
        cellW = w / cols;

        // aim for 3 rows (9 cells at 3 columns) — shrink thumbnails to
        // fit the available height rather than showing fewer rows
        int avail = h - headerH;
        rowsVis = 3;
        if (avail < 3 * 72) {          // 72px minimum per row (thumb+label)
            rowsVis = 2;
            if (avail < 2 * 72) rowsVis = 1;
        }
        cellH = avail / rowsVis;
        thumbBox = cellH - 26;
        int maxBox = cellW - 12;
        if (maxBox > 72) maxBox = 72;
        if (thumbBox > maxBox) thumbBox = maxBox;
        if (thumbBox < 24) thumbBox = 24;
    }

    // ------------------------------------------------------------------
    // Painting
    // ------------------------------------------------------------------

    protected void paint(Graphics g) {
        try {
            paintSafe(g);
        } catch (Throwable t) {
            // A KVM graphics quirk must never blank the screen: paint
            // the flat fallback and log what happened (visible via the
            // debug server's status page / tail).
            Log.add("grid: paint error - " + Log.describe(t));
            try {
                paintFallback(g);
            } catch (Throwable t2) {
            }
        }
    }

    /** Flat, dependency-free repaint — only primitives every KVM
     *  accepts. Used when the glossy path fails. */
    private void paintFallback(Graphics g) {
        int w = getWidth();
        int h = getHeight();
        g.setColor(0xF2, 0xF2, 0xF2);
        g.fillRect(0, 0, w, h);
        g.setColor(0x22, 0x55, 0xAA);
        g.fillRect(0, 0, w, headerH);
        g.setColor(0xFF, 0xFF, 0xFF);
        g.setFont(Font.getDefaultFont());
        g.drawString("Elm Uploader", 3, 2, Graphics.LEFT | Graphics.TOP);
        if (statusText.length() > 0) {
            g.drawString(statusText, w / 2, 2,
                    Graphics.HCENTER | Graphics.TOP);
        }
        if (count == 0) {
            g.setColor(0x60, 0x60, 0x60);
            g.drawString(dataReady ? "No images on the memory card."
                                   : "Scanning memory card…",
                    w / 2, headerH + 20, Graphics.HCENTER | Graphics.TOP);
            return;
        }
        Font font = Font.getDefaultFont();
        int xOff = (cellW - thumbBox) / 2;
        for (int r = 0; r < rowsVis; r++) {
            for (int c = 0; c < cols; c++) {
                int idx = (topRow + r) * cols + c;
                if (idx >= count) break;
                int x = c * cellW;
                int y = headerH + r * cellH;
                if (idx == focus) {
                    g.setColor(0xDD, 0xE6, 0xF5);
                    g.fillRect(x + 2, y + 2, cellW - 4, cellH - 6);
                } else {
                    g.setColor(0xE8, 0xE8, 0xE8);
                    g.fillRect(x + 2, y + 2, cellW - 4, cellH - 6);
                }
                if (selected[idx]) {
                    g.setColor(0x00, 0x77, 0xBB);
                    g.fillRect(x + 2, y + 2, 4, cellH - 6);
                }
                int tx = x + xOff;
                int ty = y + 4;
                if (thumbs[idx] != null) {
                    g.drawImage(thumbs[idx], tx + thumbBox / 2,
                            ty + thumbBox / 2,
                            Graphics.HCENTER | Graphics.VCENTER);
                } else {
                    g.setColor(0xC8, 0xC8, 0xC8);
                    g.fillRect(tx, ty, thumbBox, thumbBox);
                    g.setColor(0x80, 0x80, 0x80);
                    g.drawRect(tx, ty, thumbBox, thumbBox);
                }
                if (sent[idx]) {
                    g.setColor(0x00, 0xA0, 0x00);
                    g.fillArc(x + cellW - 14, ty + 2, 8, 8, 0, 360);
                }
                String name = "";
                try {
                    String p = getPath(idx);
                    name = p.substring(p.lastIndexOf('/') + 1);
                } catch (RuntimeException e) {
                }
                g.setColor(0x20, 0x20, 0x20);
                g.drawString(truncate(font, name, cellW - 6), x + 4,
                        ty + thumbBox + 2, Graphics.LEFT | Graphics.TOP);
                if (idx == focus) {
                    g.setColor(0x22, 0x55, 0xAA);
                    g.drawRect(x + 2, y + 2, cellW - 5, cellH - 7);
                    g.drawRect(x + 1, y + 1, cellW - 3, cellH - 5);
                }
            }
        }
    }

    private void paintSafe(Graphics g) {
        layout();
        int w = getWidth();
        int h = getHeight();

        paintHeader(g, w);

        // background
        g.setColor(BODY_BG);
        g.fillRect(0, headerH, w, h - headerH);

        if (count == 0) {
            g.setColor(0x80, 0x80, 0x80);
            String msg = dataReady ? "No images on the memory card."
                                   : "Scanning memory card…";
            g.setFont(smallFont);
            g.drawString(msg, w / 2, headerH + 24, Graphics.HCENTER | Graphics.TOP);
            requestThumbs(0, 0);
            return;
        }

        int xOff = (cellW - thumbBox) / 2;

        for (int r = 0; r < rowsVis; r++) {
            for (int c = 0; c < cols; c++) {
                int idx = (topRow + r) * cols + c;
                if (idx >= count) break;

                int x = c * cellW;
                int y = headerH + r * cellH;

                // card shadow (1px bottom-right offset — the classic
                // 2010 "physical" look)
                g.setColor(CARD_SHADOW);
                g.fillRoundRect(x + 4, y + 4, cellW - 6, cellH - 7, 6, 6);

                // card body — focused cells get the glossy blue fill,
                // selected ones the amber gradient
                if (idx == focus) {
                    gradient(g, x + 2, y + 2, cellW - 5, cellH - 7,
                            FOCUS_TOP, FOCUS_BOT, 6);
                } else if (selected[idx]) {
                    gradient(g, x + 2, y + 2, cellW - 5, cellH - 7,
                            SEL_TOP, SEL_BOT, 6);
                } else {
                    g.setColor(CARD_BG);
                    g.fillRoundRect(x + 2, y + 2, cellW - 5, cellH - 7, 6, 6);
                }

                // top gloss band (upper 40% of the card, lighter)
                int glossH = (cellH - 7) * 2 / 5;
                int glossTop = 0xFFFFFF;
                int glossBot = 0xF2F6FA;
                if (idx == focus) {
                    glossTop = FOCUS_GLOSS;
                    glossBot = FOCUS_TOP;
                } else if (selected[idx]) {
                    glossTop = 0xFFD9A0;
                    glossBot = SEL_TOP;
                }
                gradient(g, x + 3, y + 3, cellW - 7, glossH,
                        glossTop, glossBot, 6);

                // thumbnail
                int tx = x + xOff;
                int ty = y + 4;
                if (thumbs[idx] != null) {
                    g.drawImage(thumbs[idx], tx + thumbBox / 2,
                            ty + thumbBox / 2,
                            Graphics.HCENTER | Graphics.VCENTER);
                } else {
                    g.setColor(0xC8, 0xC8, 0xC8);
                    g.fillRect(tx, ty, thumbBox, thumbBox);
                    g.setColor(0x80, 0x80, 0x80);
                    g.drawRect(tx, ty, thumbBox, thumbBox);
                    if (state[idx] == STATE_FAILED) {
                        g.setFont(smallFont);
                        g.drawString("...", tx + thumbBox / 2,
                                ty + thumbBox / 2 - 6,
                                Graphics.HCENTER | Graphics.TOP);
                    }
                }

                // sent orb (green = already on the server, like albumX10)
                if (sent[idx]) {
                    int ox = x + cellW - 16;
                    int oy = ty + 3;
                    g.setColor(SENT_DARK);
                    g.fillArc(ox, oy, 11, 11, 0, 360);
                    g.setColor(SENT_GREEN);
                    g.fillArc(ox + 1, oy + 1, 9, 9, 0, 360);
                    g.setColor(0xB6, 0xE8, 0xB6);
                    g.fillArc(ox + 2, oy + 2, 4, 4, 0, 360);
                }

                // name (clipped to the cell; derived from the path —
                // wrapped because a rescan may be mid-rebuild)
                String name = "";
                try {
                    String p = getPath(idx);
                    name = p.substring(p.lastIndexOf('/') + 1);
                } catch (RuntimeException e) {
                }
                g.setFont(labelFont);
                if (idx == focus || selected[idx]) {
                    g.setColor(0xFF, 0xFF, 0xFF);
                } else {
                    g.setColor(TEXT_DARK);
                }
                g.drawString(truncate(labelFont, name, cellW - 8), x + 5,
                        ty + thumbBox + 3, Graphics.LEFT | Graphics.TOP);

                // focus ring
                if (idx == focus) {
                    g.setColor(0xFF, 0xFF, 0xFF);
                    g.drawRoundRect(x + 2, y + 2, cellW - 5, cellH - 7, 6, 6);
                    g.setColor(FOCUS_BOT);
                    g.drawRoundRect(x + 1, y + 1, cellW - 3, cellH - 5, 7, 7);
                }
            }
        }

        // scrollbar if there are more rows than fit
        int totalRows = (count + cols - 1) / cols;
        if (totalRows > rowsVis) {
            int trackTop = headerH + 2;
            int trackH = h - headerH - 4;
            int barH = trackH * rowsVis / totalRows;
            int span = totalRows - rowsVis;
            if (span < 1) span = 1;
            int barY = trackTop + (trackH - barH) * topRow / span;
            g.setColor(0xB0, 0xBC, 0xCC);
            g.fillRoundRect(w - 5, barY, 4, barH, 2, 2);
        }

        requestThumbs(topRow * cols, (topRow + rowsVis) * cols);
    }

    /** Glossy gradient header: blue banded fill, white title on a
     *  rounded logo tile, status line, and an upload progress bar. */
    private void paintHeader(Graphics g, int w) {
        gradient(g, 0, 0, w, headerH, HDR_TOP, HDR_BOT, 0);

        // gloss band across the upper half
        gradient(g, 0, 1, w, headerH / 2 - 1, HDR_GLOSS, HDR_TOP, 0);

        // bottom edge line
        g.setColor(HDR_EDGE);
        g.drawLine(0, headerH - 1, w, headerH - 1);

        // logo tile — rounded square with a lighter gradient
        int tile = headerH - 10;
        gradient(g, 3, 5, tile, tile, 0x7FB2E8, 0x2F72B8, 4);
        g.setColor(0xFF, 0xFF, 0xFF);
        g.setFont(miniFont);
        // NB: text anchors may not use VCENTER (image-only) — strict
        // KVMs throw IllegalArgumentException and abort the whole paint
        g.drawString("EU", 3 + tile / 2,
                5 + (tile - miniFont.getHeight()) / 2,
                Graphics.HCENTER | Graphics.TOP);

        g.setFont(titleFont);
        g.setColor(0xFF, 0xFF, 0xFF);
        if (statusText.length() > 0) {
            // leave room for the % label while a transfer is running
            int maxW = uploadPercent >= 0 ? w - 64 : w - 16;
            g.setFont(smallFont);
            g.drawString(truncate(smallFont, statusText, maxW),
                    w / 2, 4, Graphics.HCENTER | Graphics.TOP);
        } else {
            g.drawString(headerText, 3 + tile + 5,
                    (headerH - titleFont.getHeight()) / 2,
                    Graphics.LEFT | Graphics.TOP);
        }

        // upload progress bar (only while a transfer is active)
        if (uploadPercent >= 0) {
            int barW = w - 10;
            int barH = 5;
            int barY = headerH - barH - 3;
            g.setColor(BAR_TRACK);
            g.fillRoundRect(5, barY, barW, barH, 3, 3);
            int fillW = barW * uploadPercent / 100;
            if (fillW > 2) {
                gradient(g, 6, barY + 1, fillW - 2, barH - 2,
                        BAR_TOP, BAR_BOT, 2);
            }
            g.setFont(miniFont);
            g.setColor(0xFF, 0xFF, 0xFF);
            g.drawString(uploadPercent + "%", w - 6, barY - miniFont.getHeight() - 1,
                    Graphics.RIGHT | Graphics.TOP);
        }
    }

    /** Vertical banded gradient — the classic J2ME fake (MIDP has no
     *  gradient primitive): horizontal strips interpolating two RGB
     *  colors. Only the first/last strip is rounded so the middle
     *  strips keep straight side edges (rounding every strip scallops
     *  them). radius 0 = square fill. */
    private static void gradient(Graphics g, int x, int y, int w, int h,
                                 int rgbTop, int rgbBot, int radius) {
        if (w <= 0 || h <= 0) return;
        int bands = h < 12 ? h : 12;
        if (bands < 1) return;
        int bandH = h / bands;
        int rem = h - bandH * bands;
        int yCur = y;
        for (int i = 0; i < bands; i++) {
            int bh = bandH + (i < rem ? 1 : 0);
            if (bh <= 0) continue;
            int c = interp(rgbTop, rgbBot, bands == 1 ? 0 : i * 100 / (bands - 1));
            g.setColor(c >> 16 & 0xFF, c >> 8 & 0xFF, c & 0xFF);
            if (radius > 0 && (i == 0 || i == bands - 1)) {
                // clamp the arc to the band — some KVMs reject arcs
                // larger than the rectangle
                int aw = radius < w ? radius : w;
                int ah = radius < bh ? radius : bh;
                g.fillRoundRect(x, yCur, w, bh, aw, ah);
            } else {
                g.fillRect(x, yCur, w, bh);
            }
            yCur += bh;
        }
    }

    private static int interp(int a, int b, int t) {
        int ar = a >> 16 & 0xFF, ag = a >> 8 & 0xFF, ab = a & 0xFF;
        int br = b >> 16 & 0xFF, bg = b >> 8 & 0xFF, bb = b & 0xFF;
        return (ar + (br - ar) * t / 100) << 16
                | (ag + (bg - ag) * t / 100) << 8
                | (ab + (bb - ab) * t / 100);
    }

    /** Font lookup that survives a null return from the stubs. */
    private static Font skinFont(int style, int size) {
        try {
            Font f = Font.getFont(Font.FACE_SYSTEM, style, size);
            if (f != null) return f;
        } catch (Throwable t) {
        }
        return Font.getDefaultFont();
    }

    private static String truncate(Font font, String s, int maxW) {
        if (s.length() <= 4) return s;
        if (font.stringWidth(s) <= maxW) return s;
        while (s.length() > 4 && font.stringWidth(s) > maxW - 8) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "...";
    }

    /**
     * Ask ThumbLoader for the visible page and drop cached thumbs well
     * outside it (bounds memory like albumX10's thumbnail LRU).
     */
    private void requestThumbs(int start, int end) {
        if (end > count) end = count;
        if (start >= end) return;
        if (start == lastReqStart && end == lastReqEnd) return;
        lastReqStart = start;
        lastReqEnd = end;

        // evict everything outside [start - page, end + page]
        int margin = rowsVis * cols;
        int evictFrom = start - margin;
        int evictTo = end + margin;
        for (int i = 0; i < count; i++) {
            if (i < evictFrom || i >= evictTo) {
                if (state[i] != STATE_MISSING) {
                    state[i] = STATE_MISSING;
                    thumbs[i] = null;
                }
            }
        }
        loader.request(start, end);
    }

    // ------------------------------------------------------------------
    // Navigation
    // ------------------------------------------------------------------

    private void moveFocus(int delta) {
        if (count == 0) return;
        int nf = focus + delta;
        if (nf < 0) nf = 0;
        if (nf > count - 1) nf = count - 1;
        if (nf != focus) {
            focus = nf;
            ensureVisible();
            repaint();
        }
    }

    private void pageScroll(int rows) {
        if (count == 0) return;
        int totalRows = (count + cols - 1) / cols;
        int maxTop = totalRows - rowsVis;
        if (maxTop < 0) maxTop = 0;
        topRow += rows;
        if (topRow < 0) topRow = 0;
        if (topRow > maxTop) topRow = maxTop;
        int focusRow = focus / cols;
        if (focusRow < topRow) focus = topRow * cols;
        if (focusRow >= topRow + rowsVis) focus = (topRow + rowsVis - 1) * cols;
        if (focus > count - 1) focus = count - 1;
        repaint();
    }

    private void ensureVisible() {
        int focusRow = focus / cols;
        if (focusRow < topRow) topRow = focusRow;
        int totalRows = (count + cols - 1) / cols;
        int maxTop = totalRows - rowsVis;
        if (maxTop < 0) maxTop = 0;
        if (topRow > maxTop) topRow = maxTop;
        if (focusRow >= topRow + rowsVis) {
            topRow = focusRow - rowsVis + 1;
        }
    }

    protected void keyPressed(int keyCode) {
        try {
            handleKey(keyCode);
        } catch (Throwable t) {
            // never let a keypad error kill the UI thread
            Log.add("grid: key error - " + Log.describe(t));
        }
    }

    private void handleKey(int keyCode) {
        int action = 0;
        try {
            action = getGameAction(keyCode);
        } catch (IllegalArgumentException e) {
            action = 0;
        }

        if (action == Canvas.UP) {
            moveFocus(-cols);
        } else if (action == Canvas.DOWN) {
            moveFocus(cols);
        } else if (action == Canvas.LEFT) {
            moveFocus(-1);
        } else if (action == Canvas.RIGHT) {
            moveFocus(1);
        } else if (action == Canvas.FIRE) {
            if (count > 0) {
                selected[focus] = !selected[focus];
                repaint();
            }
        } else if (keyCode == Canvas.KEY_STAR) {
            pageScroll(-rowsVis);
        } else if (keyCode == Canvas.KEY_POUND) {
            pageScroll(rowsVis);
        }
    }

    // ------------------------------------------------------------------
    // Image scaling (MIDP has no scaled draw)
    // ------------------------------------------------------------------

    /** Nearest-neighbour downscale to fit a box, preserving aspect. */
    static Image scaleToFit(Image src, int box) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        if (sw <= box && sh <= box) return src;

        int dw;
        int dh;
        if (sw >= sh) {
            dw = box;
            dh = sh * box / sw;
        } else {
            dh = box;
            dw = sw * box / sh;
        }
        if (dw < 1) dw = 1;
        if (dh < 1) dh = 1;

        int[] srcRgb = new int[sw * sh];
        src.getRGB(srcRgb, 0, sw, 0, 0, sw, sh);
        int[] dstRgb = new int[dw * dh];
        for (int y = 0; y < dh; y++) {
            int sy = y * sh / dh;
            for (int x = 0; x < dw; x++) {
                dstRgb[y * dw + x] = srcRgb[sy * sw + (x * sw / dw)];
            }
        }
        return Image.createRGBImage(dstRgb, dw, dh, true);
    }
}
