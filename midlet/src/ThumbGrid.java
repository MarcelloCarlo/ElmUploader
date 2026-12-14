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
 */
public class ThumbGrid extends Canvas {

    static final int STATE_MISSING = 0;
    static final int STATE_OK = 1;
    static final int STATE_FAILED = 2;

    private ElmUploader app;
    private ThumbLoader loader;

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

    private int cols = 3;
    private int cellW = 80;
    private int cellH = 96;
    private int thumbBox = 64;
    private int headerH = 22;
    private int rowsVis = 3;

    private int lastReqStart = -1;
    private int lastReqEnd = -1;

    public ThumbGrid(ElmUploader app) {
        this.app = app;
        this.loader = new ThumbLoader(this);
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
        statusText = status;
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
        layout();
        int w = getWidth();
        int h = getHeight();

        // header — while the app is busy (counting / reading dates) the
        // progress line REPLACES the title; when idle it's "Elm Uploader"
        g.setColor(0x22, 0x55, 0xAA);
        g.fillRect(0, 0, w, headerH);
        g.setColor(0xFF, 0xFF, 0xFF);
        g.setFont(Font.getDefaultFont());
        if (statusText.length() > 0) {
            g.drawString(statusText, w / 2, 2, Graphics.HCENTER | Graphics.TOP);
        } else {
            g.drawString(headerText, 3, 2, Graphics.LEFT | Graphics.TOP);
        }
        g.setColor(0x22, 0x55, 0xAA);
        g.drawLine(0, headerH - 1, w, headerH - 1);

        // background
        g.setColor(0xF2, 0xF2, 0xF2);
        g.fillRect(0, headerH, w, h - headerH);

        if (count == 0) {
            g.setColor(0x60, 0x60, 0x60);
            String msg = dataReady ? "No images on the memory card."
                                   : "Scanning memory card…";
            g.drawString(msg, w / 2, headerH + 20, Graphics.HCENTER | Graphics.TOP);
            requestThumbs(0, 0);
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

                // cell background
                if (idx == focus) {
                    g.setColor(0xDD, 0xE6, 0xF5);
                    g.fillRect(x + 2, y + 2, cellW - 4, cellH - 6);
                } else {
                    g.setColor(0xE8, 0xE8, 0xE8);
                    g.fillRect(x + 2, y + 2, cellW - 4, cellH - 6);
                }

                // selection mark (accent left bar)
                if (selected[idx]) {
                    g.setColor(0x00, 0x77, 0xBB);
                    g.fillRect(x + 2, y + 2, 4, cellH - 6);
                }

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
                        g.drawString("...", tx + thumbBox / 2,
                                ty + thumbBox / 2 - 6,
                                Graphics.HCENTER | Graphics.TOP);
                    }
                }

                // sent dot (green = already on the server, like albumX10)
                if (sent[idx]) {
                    g.setColor(0x00, 0xA0, 0x00);
                    g.fillArc(x + cellW - 14, ty + 2, 8, 8, 0, 360);
                }

                // name (clipped to the cell; derived from the path —
                // wrapped because a rescan may be mid-rebuild)
                String name = "";
                try {
                    String p = getPath(idx);
                    name = p.substring(p.lastIndexOf('/') + 1);
                } catch (RuntimeException e) {
                }
                g.setColor(0x20, 0x20, 0x20);
                g.drawString(truncate(font, name, cellW - 6), x + 4,
                        ty + thumbBox + 2, Graphics.LEFT | Graphics.TOP);

                // focus border
                if (idx == focus) {
                    g.setColor(0x22, 0x55, 0xAA);
                    g.drawRect(x + 2, y + 2, cellW - 5, cellH - 7);
                    g.drawRect(x + 1, y + 1, cellW - 3, cellH - 5);
                }
            }
        }

        // scrollbar if there are more rows than fit
        int totalRows = (count + cols - 1) / cols;
        if (totalRows > rowsVis) {
            int barX = w - 4;
            int barH = (h - headerH) * rowsVis / totalRows;
            int barY = headerH + (h - headerH) * topRow / totalRows;
            g.setColor(0xAA, 0xAA, 0xAA);
            g.fillRect(barX, barY, 3, barH);
        }

        requestThumbs(topRow * cols, (topRow + rowsVis) * cols);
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
