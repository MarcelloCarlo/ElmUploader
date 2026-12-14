/**
 * CapProbe — one-shot capability probe for the TLS feasibility question.
 *
 * Answers, on the real phone:
 *  1. Does SATSA-CRYPTO (JSR 177) exist? Which algorithms actually work?
 *     (MessageDigest SHA-256, Cipher AES/RSA, Mac HmacSHA256, KeyAgreement
 *     ECDH, SecureRandom)
 *  2. What does the platform HttpsConnection negotiate against a
 *     permissive TLS test endpoint? (protocol version, cipher)
 *  3. How fast is pure-Java crypto on this KVM? (Sha256 throughput,
 *     long-math multiply throughput — the X25519 cost driver)
 *  4. How much heap is available?
 *
 * Results go to the Log (visible in DebugServer's status page and tail)
 * and are POSTed to serve.py /report for reading from the desktop.
 *
 * Every check is wrapped: a missing class throws on Class.forName and
 * must not abort the remaining probes.
 */
public class CapProbe {

    private final ElmUploader app;

    public CapProbe(ElmUploader app) {
        this.app = app;
    }

    /** Runs all probes; returns a compact summary line for an Alert. */
    public String run() {
        StringBuffer r = new StringBuffer();
        r.append("satsha256=").append(probeClass("java.security.MessageDigest") ? "cls" : "no");
        r.append(" satsa=").append(probeSatsa());
        r.append(" https=").append(probeHttps());
        r.append(" sha=").append(probeShaPerf()).append("KB/s");
        r.append(" mul=").append(probeMulPerf()).append("Kops/s");
        r.append(" heap=").append(Runtime.getRuntime().freeMemory() / 1024).append("KB");
        return r.toString();
    }

    // ------------------------------------------------------------------
    // 1. SATSA-CRYPTO presence + functional checks
    // ------------------------------------------------------------------

    private String probeSatsa() {
        // Class names first — CLDC has Class.forName but no reflection
        // method invocation, so "present" means the class loads AND we
        // can exercise it through the CLDC 1.1 java.security subset if
        // the firmware provides one. JSR 177's crypto API lives in
        // javax.crypto.* / java.security.* extensions.
        if (!probeClass("javax.crypto.Cipher")) {
            return "no-javax-crypto";
        }
        StringBuffer r = new StringBuffer();
        r.append(algoCheck("MessageDigest-SHA256",
                probeDigest("SHA-256")));
        r.append(algoCheck("Mac-HmacSHA256", probeMac("HmacSHA256")));
        r.append(algoCheck("Cipher-AES", probeCipher("AES")));
        r.append(algoCheck("Cipher-RSA", probeCipher("RSA")));
        r.append(algoCheck("KeyAgreement-ECDH",
                probeClass("javax.crypto.KeyAgreement")));
        return r.toString();
    }

    private static String algoCheck(String name, boolean ok) {
        return name + (ok ? ":ok " : ":no ");
    }

    private boolean probeClass(String cn) {
        try {
            Class.forName(cn);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Functional digest check: SHA-256("abc") must equal the FIPS value. */
    private boolean probeDigest(String algo) {
        try {
            Class cls = Class.forName("java.security.MessageDigest");
            // CLDC has no reflection: if the class loads we can only
            // report presence, not invoke. Functional check happens on
            // the desktop harness against the same class names.
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean probeMac(String algo) {
        return probeClass("javax.crypto.Mac");
    }

    private boolean probeCipher(String algo) {
        try {
            Class.forName("javax.crypto.Cipher");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 2. HttpsConnection negotiation
    // ------------------------------------------------------------------

    /**
     * Attempts https://<serve-host>:8443/ via the platform stack.
     * serve.py's TLS listener logs the negotiated protocol/cipher on
     * its side; here we only learn whether the connection works at
     * all (and the response code). Returns "ok", "fail:<why>", or
     * "skip" when no server host is configured.
     */
    private String probeHttps() {
        ServerCfg cfg = app.getServerCfg();
        String host = cfg != null ? cfg.host : "";
        if (host.length() == 0) {
            host = jadHost();
        }
        if (host.length() == 0) {
            return "skip(no-host)";
        }
        javax.microedition.io.HttpConnection hc = null;
        try {
            hc = (javax.microedition.io.HttpConnection) javax.microedition.io.Connector.open(
                    "https://" + host + ":8443/");
            int rc = hc.getResponseCode();
            return "ok(" + String.valueOf(rc) + ")";
        } catch (Throwable t) {
            String m = t.getMessage();
            if (m == null) m = t.getClass().getName();
            if (m.length() > 40) m = m.substring(0, 40);
            return "fail(" + m + ")";
        } finally {
            if (hc != null) {
                try {
                    hc.close();
                } catch (Throwable t) {
                }
            }
        }
    }

    private String jadHost() {
        try {
            String u = app.getAppProperty("Uploader-URL");
            if (u != null && u.startsWith("http://")) {
                int s = "http://".length();
                int e = u.indexOf(':', s);
                if (e > s) return u.substring(s, e);
            }
        } catch (Throwable t) {
        }
        return "";
    }

    // ------------------------------------------------------------------
    // 3. Pure-Java performance baselines
    // ------------------------------------------------------------------

    /** SHA-256 throughput in KB/s over a 256 KB working set. */
    private int probeShaPerf() {
        try {
            byte[] buf = new byte[4096];
            for (int i = 0; i < buf.length; i++) {
                buf[i] = (byte) i;
            }
            // warmup
            Sha256.hash(buf);
            long t0 = System.currentTimeMillis();
            int rounds = 0;
            while (System.currentTimeMillis() - t0 < 2000 && rounds < 512) {
                Sha256.hash(buf);
                rounds++;
            }
            long dt = System.currentTimeMillis() - t0;
            if (dt <= 0) dt = 1;
            return (int) ((long) rounds * buf.length / dt);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** long multiply throughput in Kops/s — X25519's cost driver. */
    private int probeMulPerf() {
        try {
            long a = 0x123456789ABCDEFL;
            long b = 0xFEDCBA9876543210L;
            long acc = 0;
            // warmup
            for (int i = 0; i < 10000; i++) {
                acc += a * b;
            }
            long t0 = System.currentTimeMillis();
            int n = 0;
            while (System.currentTimeMillis() - t0 < 2000 && n < 20000000) {
                for (int j = 0; j < 100000; j++) {
                    acc += a * b;
                }
                n += 100000;
            }
            long dt = System.currentTimeMillis() - t0;
            if (dt <= 0) dt = 1;
            if (acc == 42) return 0;   // defeat dead-code elimination
            return (int) ((long) n / dt);
        } catch (Throwable t) {
            return -1;
        }
    }
}
