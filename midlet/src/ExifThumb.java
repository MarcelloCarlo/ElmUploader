import java.util.Calendar;

/**
 * Extracts the JPEG thumbnail embedded in a photo's EXIF APP1 segment.
 *
 * Camera JPEGs (including the Elm's) carry a small (~160x120) thumbnail
 * right at the front of the file. Decoding the full 5MP image would blow
 * the KVM heap; this reads the first bytes of the file, walks the JPEG
 * segment markers to APP1 ("Exif\0\0"), parses the TIFF IFD chain, and
 * returns the embedded thumbnail JPEG bytes — ready for Image.createImage.
 *
 * extractDate() pulls the capture date (DateTimeOriginal) from the same
 * data — used to sort the grid by true "date taken".
 *
 * Returns null when there is no usable thumbnail (e.g. PNG files).
 */
public class ExifThumb {

    /**
     * @param jpeg the first bytes of a JPEG file (at least ~16KB; the
     *             thumbnail lives near the front, well inside 64KB)
     * @return embedded thumbnail JPEG bytes, or null
     */
    public static byte[] extract(byte[] jpeg) {
        try {
            if (jpeg == null || jpeg.length < 12) return null;
            if ((jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) return null;

            int pos = 2;
            while (pos + 4 <= jpeg.length) {
                if ((jpeg[pos] & 0xFF) != 0xFF) return null;
                int marker = jpeg[pos + 1] & 0xFF;

                if (marker == 0xFF) {           // padding bytes
                    pos++;
                    continue;
                }
                if (marker == 0xD8 || marker == 0x01
                        || (marker >= 0xD0 && marker <= 0xD7)) {
                    pos += 2;                   // standalone markers, no length
                    continue;
                }
                if (marker == 0xDA) return null; // start of scan — gave up

                int len = ((jpeg[pos + 2] & 0xFF) << 8) | (jpeg[pos + 3] & 0xFF);
                if (len < 2) return null;

                if (marker == 0xE1) {           // APP1
                    int dataStart = pos + 4;
                    if (dataStart + 6 < jpeg.length
                            && jpeg[dataStart] == 'E' && jpeg[dataStart + 1] == 'x'
                            && jpeg[dataStart + 2] == 'i' && jpeg[dataStart + 3] == 'f'
                            && jpeg[dataStart + 4] == 0 && jpeg[dataStart + 5] == 0) {
                        int segEnd = pos + 2 + len;
                        byte[] thumb = parseTiff(jpeg, dataStart + 6, segEnd);
                        if (thumb != null) {
                            return thumb;
                        }
                    }
                }
                pos += 2 + len;
            }
        } catch (RuntimeException e) {
        }
        return null;
    }

    /**
     * Extracts the capture date ("date taken") from EXIF:
     * DateTimeOriginal (0x9003) > DateTimeDigitized (0x9004) > DateTime
     * (0x0132). The EXIF sub-IFD is reached through IFD0 tag 0x8769.
     *
     * @param jpeg the first bytes of a JPEG file (16KB is plenty)
     * @return epoch millis, or -1 when no date is present
     */
    public static long extractDate(byte[] jpeg) {
        try {
            int tiff = findTiff(jpeg);
            if (tiff < 0) return -1;

            boolean bigEndian = isBigEndian(jpeg, tiff);
            int ifd0 = tiff + readInt(jpeg, tiff + 4, bigEndian);
            if (ifd0 + 2 > jpeg.length) return -1;

            int entries = readShort(jpeg, ifd0, bigEndian);
            int exifIfd = -1;
            long fallback = -1;

            for (int i = 0; i < entries; i++) {
                int e = ifd0 + 2 + i * 12;
                if (e + 12 > jpeg.length) break;
                int tag = readShort(jpeg, e, bigEndian);
                if (tag == 0x8769) {                        // ExifIFD pointer
                    exifIfd = tiff + readInt(jpeg, e + 8, bigEndian);
                } else if (tag == 0x0132) {                 // DateTime (IFD0)
                    fallback = readExifDate(jpeg, tiff, e, bigEndian);
                }
            }

            if (exifIfd > 0 && exifIfd + 2 <= jpeg.length) {
                int subEntries = readShort(jpeg, exifIfd, bigEndian);
                for (int i = 0; i < subEntries; i++) {
                    int e = exifIfd + 2 + i * 12;
                    if (e + 12 > jpeg.length) break;
                    int tag = readShort(jpeg, e, bigEndian);
                    if (tag == 0x9003 || tag == 0x9004) {   // Original/Digitized
                        long v = readExifDate(jpeg, tiff, e, bigEndian);
                        if (v > 0) return v;
                    }
                }
            }
            return fallback;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** Parses "YYYY:MM:DD HH:MM:SS" at the entry's value position. */
    private static long readExifDate(byte[] jpeg, int tiff, int e,
                                     boolean bigEndian) {
        int count = readInt(jpeg, e + 4, bigEndian);
        if (count < 19) return -1;
        int off = (count <= 4) ? e + 8
                               : tiff + readInt(jpeg, e + 8, bigEndian);
        if (off < 0 || off + 19 > jpeg.length) return -1;

        int y = parseNum(jpeg, off, 4);
        if (y < 1970 || y > 2200) return -1;
        if (jpeg[off + 4] != ':' || jpeg[off + 7] != ':') return -1;
        int mo = parseNum(jpeg, off + 5, 2);
        int d = parseNum(jpeg, off + 8, 2);
        if (jpeg[off + 10] != ' ') return -1;
        int hh = parseNum(jpeg, off + 11, 2);
        int mi = parseNum(jpeg, off + 14, 2);
        int ss = parseNum(jpeg, off + 17, 2);
        if (mo < 1 || mo > 12 || d < 1 || d > 31
                || hh < 0 || hh > 23 || mi < 0 || mi > 59 || ss < 0 || ss > 59) {
            return -1;
        }

        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.YEAR, y);
        cal.set(Calendar.MONTH, mo - 1);
        cal.set(Calendar.DAY_OF_MONTH, d);
        cal.set(Calendar.HOUR_OF_DAY, hh);
        cal.set(Calendar.MINUTE, mi);
        cal.set(Calendar.SECOND, ss);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTime().getTime();
    }

    private static int parseNum(byte[] b, int pos, int len) {
        int v = 0;
        for (int i = 0; i < len; i++) {
            if (pos + i >= b.length) return -1;
            int c = b[pos + i] & 0xFF;
            if (c < '0' || c > '9') return -1;
            v = v * 10 + (c - '0');
        }
        return v;
    }

    /** Locates the TIFF header of the Exif APP1 segment, or -1. */
    private static int findTiff(byte[] jpeg) {
        if (jpeg == null || jpeg.length < 12) return -1;
        if ((jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) return -1;

        int pos = 2;
        while (pos + 4 <= jpeg.length) {
            if ((jpeg[pos] & 0xFF) != 0xFF) return -1;
            int marker = jpeg[pos + 1] & 0xFF;
            if (marker == 0xFF) { pos++; continue; }
            if (marker == 0xD8 || marker == 0x01
                    || (marker >= 0xD0 && marker <= 0xD7)) {
                pos += 2;
                continue;
            }
            if (marker == 0xDA) return -1;
            int len = ((jpeg[pos + 2] & 0xFF) << 8) | (jpeg[pos + 3] & 0xFF);
            if (len < 2) return -1;
            if (marker == 0xE1) {
                int dataStart = pos + 4;
                if (dataStart + 6 < jpeg.length
                        && jpeg[dataStart] == 'E' && jpeg[dataStart + 1] == 'x'
                        && jpeg[dataStart + 2] == 'i' && jpeg[dataStart + 3] == 'f'
                        && jpeg[dataStart + 4] == 0 && jpeg[dataStart + 5] == 0) {
                    return dataStart + 6;
                }
            }
            pos += 2 + len;
        }
        return -1;
    }

    private static boolean isBigEndian(byte[] jpeg, int tiff) {
        return jpeg[tiff] == 'M' && jpeg[tiff + 1] == 'M';
    }

    /** TIFF header -> IFD0 -> next IFD (IFD1) -> JPEGInterchangeFormat(+Length). */
    private static byte[] parseTiff(byte[] jpeg, int tiff, int segEnd) {
        if (tiff + 8 > jpeg.length) return null;

        boolean bigEndian;
        if (jpeg[tiff] == 'M' && jpeg[tiff + 1] == 'M') {
            bigEndian = true;
        } else if (jpeg[tiff] == 'I' && jpeg[tiff + 1] == 'I') {
            bigEndian = false;
        } else {
            return null;
        }

        int ifd0Off = readInt(jpeg, tiff + 4, bigEndian);
        if (ifd0Off <= 0) return null;
        int ifd0 = tiff + ifd0Off;
        if (ifd0 + 2 > jpeg.length) return null;

        int entries0 = readShort(jpeg, ifd0, bigEndian);
        int ifd0End = ifd0 + 2 + entries0 * 12 + 4;
        if (ifd0End > jpeg.length) return null;

        int nextIfdOff = readInt(jpeg, ifd0End - 4, bigEndian);
        if (nextIfdOff <= 0) return null;

        int ifd1 = tiff + nextIfdOff;
        if (ifd1 + 2 > jpeg.length) return null;

        int entries = readShort(jpeg, ifd1, bigEndian);
        int thumbOff = -1;
        int thumbLen = 0;

        for (int i = 0; i < entries; i++) {
            int e = ifd1 + 2 + i * 12;
            if (e + 12 > jpeg.length) break;
            int tag = readShort(jpeg, e, bigEndian);
            int count = readInt(jpeg, e + 4, bigEndian);
            int value = readInt(jpeg, e + 8, bigEndian);

            if (tag == 0x0201 && thumbOff < 0) {          // JPEGInterchangeFormat
                thumbOff = value;
            } else if (tag == 0x0202) {                   // JPEGInterchangeFormatLength
                // type is usually LONG; some writers use SHORT — either way
                // the byte count is the value, but fall back to the count
                thumbLen = value > 0 ? value : count;
            }
        }

        if (thumbOff < 0 || thumbLen <= 0) return null;

        int start = tiff + thumbOff;
        if (start < 0 || start >= jpeg.length) return null;
        if (start + thumbLen > jpeg.length) {
            thumbLen = jpeg.length - start;   // clamped by how much we read
        }
        if (thumbLen < 4) return null;

        byte[] out = new byte[thumbLen];
        System.arraycopy(jpeg, start, out, 0, thumbLen);

        // sanity: must look like a JPEG
        if ((out[0] & 0xFF) != 0xFF || (out[1] & 0xFF) != 0xD8) return null;
        return out;
    }

    private static int readInt(byte[] b, int pos, boolean bigEndian) {
        if (bigEndian) {
            return ((b[pos] & 0xFF) << 24) | ((b[pos + 1] & 0xFF) << 16)
                    | ((b[pos + 2] & 0xFF) << 8) | (b[pos + 3] & 0xFF);
        }
        return ((b[pos + 3] & 0xFF) << 24) | ((b[pos + 2] & 0xFF) << 16)
                | ((b[pos + 1] & 0xFF) << 8) | (b[pos] & 0xFF);
    }

    private static int readShort(byte[] b, int pos, boolean bigEndian) {
        if (bigEndian) {
            return ((b[pos] & 0xFF) << 8) | (b[pos + 1] & 0xFF);
        }
        return ((b[pos + 1] & 0xFF) << 8) | (b[pos] & 0xFF);
    }
}
