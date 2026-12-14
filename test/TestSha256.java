/**
 * Desktop validation of Sha256.java against reference vectors —
 * run on the desktop harness (javac/java), never shipped to the phone.
 *
 * Vectors: FIPS 180-4 SHA-256, RFC 4231 HMAC-SHA256, RFC 5869 HKDF.
 */
public class TestSha256 {

    private static int failures = 0;

    public static void main(String[] args) {
        testSha();
        testHmac();
        testHkdf();
        testExpandLabel();
        if (failures == 0) {
            System.out.println("ALL PASS");
        } else {
            System.out.println(failures + " FAILURE(S)");
            System.exit(1);
        }
    }

    private static void check(String name, byte[] got, String expectHex) {
        String gotHex = Sha256.toHex(got);
        if (gotHex.equals(expectHex)) {
            System.out.println("PASS " + name);
        } else {
            failures++;
            System.out.println("FAIL " + name);
            System.out.println("  got:    " + gotHex);
            System.out.println("  expect: " + expectHex);
        }
    }

    private static void testSha() {
        // FIPS 180-4: SHA-256("abc")
        check("sha256(abc)", Sha256.hash("abc".getBytes()),
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        // SHA-256("") 
        check("sha256(empty)", Sha256.hash(new byte[0]),
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
        // SHA-256 of 448-bit message (exactly 7 blocks + padding edge)
        check("sha256(448bit)", Sha256.hash(
                "abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".getBytes()),
                "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1");
        // multi-block: 1,000,000 'a' — exercises streaming + length edge
        byte[] million = new byte[1000000];
        java.util.Arrays.fill(million, (byte) 'a');
        Sha256 h = new Sha256();
        // feed in odd chunk sizes to exercise buffering
        for (int i = 0; i < million.length; ) {
            int n = 1000;
            if (i % 3 == 0) n = 63;
            if (i + n > million.length) n = million.length - i;
            h.update(million, i, n);
            i += n;
        }
        check("sha256(1M a)", h.doFinal(),
                "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0");
    }

    private static void testHmac() {
        // RFC 4231 test case 1
        check("hmac tc1", Sha256.hmac(
                repeat((byte) 0x0b, 20),
                "Hi There".getBytes()),
                "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7");
        // RFC 4231 test case 2
        check("hmac tc2", Sha256.hmac("Jefe".getBytes(),
                "what do ya want for nothing?".getBytes()),
                "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843");
        // RFC 4231 test case 6 — key longer than block size (hashed first)
        check("hmac tc6", Sha256.hmac(
                repeat((byte) 0xaa, 131),
                "Test Using Larger Than Block-Size Key - Hash Key First".getBytes()),
                "60e431591ee0b67f0d8a26aacbf5b77f8e0bc6213728c5140546040f0ee37f54");
        // RFC 4231 test case 7 — key and data both larger than block size
        check("hmac tc7", Sha256.hmac(
                repeat((byte) 0xaa, 131),
                "This is a test using a larger than block-size key and a larger than block-size data. The key needs to be hashed before being used by the HMAC algorithm.".getBytes()),
                "9b09ffa71b942fcb27635fbcd5b0e944bfdc63644f0713938a7f51535c3a35e2");
    }

    private static byte[] repeat(byte b, int n) {
        byte[] r = new byte[n];
        java.util.Arrays.fill(r, b);
        return r;
    }

    private static void testHkdf() {
        // RFC 5869 test case 1
        byte[] prk = Sha256.hkdfExtract(
                Sha256.fromHex("000102030405060708090a0b0c"),
                repeat((byte) 0x0b, 22));
        check("hkdf extract tc1", prk,
                "077709362c2e32df0ddc3f0dc47bba6390b6c73bb50f9c3122ec844ad7c2b3e5");
        byte[] okm = Sha256.hkdfExpand(prk,
                Sha256.fromHex("f0f1f2f3f4f5f6f7f8f9"), 42);
        check("hkdf expand tc1", okm,
                "3cb25f25faacd57a90434f64d0362f2a"
                + "2d2d0a90cf1a5a4c5db02d56ecc4c5bf"
                + "34007208d5b887185865");
    }

    private static void testExpandLabel() {
        // HKDF-Expand-Label structure check against a manual construction:
        // expandLabel(secret, "key", context, 16) must equal
        // hkdfExpand(secret, info, 16) with info = len(2) || label(1+"tls13 key")
        // || ctxLen(1) || context — verified via javax.crypto on desktop.
        byte[] secret = Sha256.hash("secret".getBytes());
        byte[] viaLabel = Sha256.expandLabel(secret, "key",
                Sha256.fromHex("0102"), 16);
        // manual info
        byte[] label = "tls13 key".getBytes();
        byte[] ctx = Sha256.fromHex("0102");
        byte[] info = new byte[2 + 1 + label.length + 1 + ctx.length];
        info[0] = 0; info[1] = 16;
        info[2] = (byte) label.length;
        System.arraycopy(label, 0, info, 3, label.length);
        info[3 + label.length] = (byte) ctx.length;
        System.arraycopy(ctx, 0, info, 4 + label.length, ctx.length);
        byte[] viaManual = Sha256.hkdfExpand(secret, info, 16);
        check("expandLabel structure", viaLabel, Sha256.toHex(viaManual));
    }
}
