/**
 * SHA-256, HMAC-SHA256 and HKDF (RFC 6234, RFC 2104, RFC 5869) —
 * CLDC 1.1 safe: int-only arithmetic, no StringBuilder, no autoboxing.
 *
 * HKDF-Expand-Label follows RFC 8446 §7.1 (the "tls13 " prefix form).
 */
public class Sha256 {

    private static final int[] K = {
        0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5,
        0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
        0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3,
        0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
        0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc,
        0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7,
        0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
        0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
        0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3,
        0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5,
        0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208,
        0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
    };

    private int[] w = new int[64];
    private int[] state = new int[8];
    private byte[] buf = new byte[64];
    private int bufLen;
    private long totalLen;

    public Sha256() {
        reset();
    }

    public void reset() {
        state[0] = 0x6a09e667;
        state[1] = 0xbb67ae85;
        state[2] = 0x3c6ef372;
        state[3] = 0xa54ff53a;
        state[4] = 0x510e527f;
        state[5] = 0x9b05688c;
        state[6] = 0x1f83d9ab;
        state[7] = 0x5be0cd19;
        bufLen = 0;
        totalLen = 0;
    }

    public void update(byte[] in) {
        update(in, 0, in.length);
    }

    public void update(byte[] in, int off, int len) {
        totalLen += len;
        while (len > 0) {
            int n = 64 - bufLen;
            if (n > len) n = len;
            System.arraycopy(in, off, buf, bufLen, n);
            bufLen += n;
            off += n;
            len -= n;
            if (bufLen == 64) {
                processBlock(buf, 0);
                bufLen = 0;
            }
        }
    }

    /** Finishes and returns the 32-byte digest; resets for reuse. */
    public byte[] doFinal() {
        long bits = totalLen << 3;
        int p = bufLen;
        buf[p++] = (byte) 0x80;
        if (p > 56) {
            while (p < 64) {
                buf[p++] = 0;
            }
            processBlock(buf, 0);
            p = 0;
        }
        while (p < 56) {
            buf[p++] = 0;
        }
        long l = bits;
        for (int i = 63; i >= 56; i--) {
            buf[i] = (byte) (l & 0xFF);
            l >>>= 8;
        }
        processBlock(buf, 0);

        byte[] out = new byte[32];
        for (int i = 0; i < 8; i++) {
            out[i * 4] = (byte) (state[i] >>> 24);
            out[i * 4 + 1] = (byte) (state[i] >>> 16);
            out[i * 4 + 2] = (byte) (state[i] >>> 8);
            out[i * 4 + 3] = (byte) state[i];
        }
        reset();
        return out;
    }

    private void processBlock(byte[] b, int off) {
        for (int i = 0; i < 16; i++) {
            w[i] = ((b[off + i * 4] & 0xFF) << 24)
                    | ((b[off + i * 4 + 1] & 0xFF) << 16)
                    | ((b[off + i * 4 + 2] & 0xFF) << 8)
                    | (b[off + i * 4 + 3] & 0xFF);
        }
        for (int i = 16; i < 64; i++) {
            int s0 = rot(w[i - 15], 7) ^ rot(w[i - 15], 18) ^ (w[i - 15] >>> 3);
            int s1 = rot(w[i - 2], 17) ^ rot(w[i - 2], 19) ^ (w[i - 2] >>> 10);
            w[i] = w[i - 16] + s0 + w[i - 7] + s1;
        }

        int a = state[0], b2 = state[1], c = state[2], d = state[3];
        int e = state[4], f = state[5], g = state[6], h = state[7];

        for (int i = 0; i < 64; i++) {
            int s1 = rot(e, 6) ^ rot(e, 11) ^ rot(e, 25);
            int ch = (e & f) ^ ((~e) & g);
            int t1 = h + s1 + ch + K[i] + w[i];
            int s0 = rot(a, 2) ^ rot(a, 13) ^ rot(a, 22);
            int maj = (a & b2) ^ (a & c) ^ (b2 & c);
            int t2 = s0 + maj;
            h = g;
            g = f;
            f = e;
            e = d + t1;
            d = c;
            c = b2;
            b2 = a;
            a = t1 + t2;
        }

        state[0] += a;
        state[1] += b2;
        state[2] += c;
        state[3] += d;
        state[4] += e;
        state[5] += f;
        state[6] += g;
        state[7] += h;
    }

    /** ROTR^n(x) — FIPS 180-4 uses right rotations throughout. */
    private static int rot(int x, int n) {
        return (x >>> n) | (x << (32 - n));
    }

    // ------------------------------------------------------------------
    // One-shot helpers
    // ------------------------------------------------------------------

    public static byte[] hash(byte[] in) {
        Sha256 h = new Sha256();
        h.update(in);
        return h.doFinal();
    }

    // ------------------------------------------------------------------
    // HMAC-SHA256 (RFC 2104)
    // ------------------------------------------------------------------

    public static byte[] hmac(byte[] key, byte[] in) {
        byte[] k = key;
        if (k.length > 64) {
            k = hash(k);
        }
        byte[] ipad = new byte[64];
        byte[] opad = new byte[64];
        for (int i = 0; i < 64; i++) {
            byte kb = i < k.length ? k[i] : (byte) 0;
            ipad[i] = (byte) (kb ^ 0x36);
            opad[i] = (byte) (kb ^ 0x5C);
        }
        Sha256 inner = new Sha256();
        inner.update(ipad);
        inner.update(in);
        byte[] innerHash = inner.doFinal();
        Sha256 outer = new Sha256();
        outer.update(opad);
        outer.update(innerHash);
        return outer.doFinal();
    }

    // ------------------------------------------------------------------
    // HKDF (RFC 5869) + TLS 1.3 labels (RFC 8446 §7.1)
    // ------------------------------------------------------------------

    public static byte[] hkdfExtract(byte[] salt, byte[] ikm) {
        return hmac(salt, ikm);
    }

    public static byte[] hkdfExpand(byte[] prk, byte[] info, int len) {
        byte[] out = new byte[len];
        int pos = 0;
        byte[] t = new byte[0];
        int counter = 1;
        byte[] cb = new byte[1];
        while (pos < len) {
            cb[0] = (byte) counter;
            // T(i) = HMAC(PRK, T(i-1) || info || i)  (RFC 5869 §2.3)
            byte[] data = new byte[t.length + info.length + 1];
            System.arraycopy(t, 0, data, 0, t.length);
            System.arraycopy(info, 0, data, t.length, info.length);
            data[data.length - 1] = cb[0];
            t = hmac(prk, data);
            int n = t.length;
            if (n > len - pos) n = len - pos;
            System.arraycopy(t, 0, out, pos, n);
            pos += n;
            counter++;
        }
        return out;
    }

    /**
     * HKDF-Expand-Label from RFC 8446: label is prefixed with "tls13 ".
     * context may be null/empty.
     */
    public static byte[] expandLabel(byte[] secret, String label,
                                     byte[] context, int len) {
        byte[] fullLabel = new byte[6 + label.length()];
        fullLabel[0] = 't';
        fullLabel[1] = 'l';
        fullLabel[2] = 's';
        fullLabel[3] = '1';
        fullLabel[4] = '3';
        fullLabel[5] = ' ';
        for (int i = 0; i < label.length(); i++) {
            fullLabel[6 + i] = (byte) label.charAt(i);
        }

        int ctxLen = context == null ? 0 : context.length;
        byte[] info = new byte[2 + 1 + fullLabel.length + 1 + ctxLen];
        info[0] = (byte) (len >>> 8);
        info[1] = (byte) len;
        info[2] = (byte) fullLabel.length;
        System.arraycopy(fullLabel, 0, info, 3, fullLabel.length);
        info[3 + fullLabel.length] = (byte) ctxLen;
        if (ctxLen > 0) {
            System.arraycopy(context, 0, info, 4 + fullLabel.length, ctxLen);
        }
        return hkdfExpand(secret, info, len);
    }

    /**
     * Derive-Secret from RFC 8446 §7.1:
     * HKDF-Expand-Label(secret, label, Hash(messages), Hash.length)
     */
    public static byte[] deriveSecret(byte[] secret, String label,
                                      byte[] transcriptHash) {
        return expandLabel(secret, label, transcriptHash, 32);
    }

    // ------------------------------------------------------------------
    // Hex helpers (CLDC has no Integer.toHexString)
    // ------------------------------------------------------------------

    private static final char[] HEXC = {
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
    };

    public static String toHex(byte[] b) {
        StringBuffer sb = new StringBuffer(b.length * 2);
        for (int i = 0; i < b.length; i++) {
            sb.append(HEXC[(b[i] >>> 4) & 0xF]);
            sb.append(HEXC[b[i] & 0xF]);
        }
        return sb.toString();
    }

    public static byte[] fromHex(String s) {
        int n = s.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            int hi = hexVal(s.charAt(i * 2));
            int lo = hexVal(s.charAt(i * 2 + 1));
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static int hexVal(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return 0;
    }
}
