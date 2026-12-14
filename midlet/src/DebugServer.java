import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import javax.microedition.io.Connector;
import javax.microedition.io.HttpConnection;
import javax.microedition.io.ServerSocketConnection;
import javax.microedition.io.SocketConnection;
import javax.microedition.io.StreamConnection;

/**
 * Debug server — two channels, enabled from Settings ("Debug mode"):
 *
 * 1. Phone-hosted HTTP (default :8081) — some firmwares block listening
 *    sockets in MIDlets, so this may fail (an alert says so; the log has
 *    details):
 *      curl http://<phone-ip>:8081/        status + log
 *      curl -N http://<phone-ip>:8081/tail live stream
 *
 * 2. Push fallback (always runs when debug is on): every 2s the app
 *    POSTs new log lines to serve.py on the Mac (derived from the
 *    configured HTTP URL, /report endpoint). serve.py prints them and
 *    keeps the latest per device:
 *      curl http://<mac-ip>:8080/report
 *
 * Both are LAN-only, no auth. The phone will ask for permission when
 * connections start (say yes).
 */
public class DebugServer implements Runnable {

    private ElmUploader app;
    private ServerSocketConnection ssc;
    private Thread acceptThread;
    private Pusher pusher;
    private volatile boolean running = false;
    private int activeHandlers = 0;

    public DebugServer(ElmUploader app) {
        this.app = app;
    }

    public boolean isRunning() {
        return running;
    }

    public void start(int port) {
        if (running) {
            return;
        }
        running = true;

        // push channel works regardless of whether the listen socket binds
        pusher = new Pusher(app);
        new Thread(pusher).start();

        try {
            ssc = (ServerSocketConnection) Connector.open("socket://:" + port);
            acceptThread = new Thread(this);
            acceptThread.start();
            Log.add("debug: listening on :" + String.valueOf(port));
        } catch (IOException e) {
            Log.add("debug: cannot listen on :" + String.valueOf(port)
                    + " - " + Log.describe(e));
            app.debugStartFailed(Log.describe(e));
        } catch (Throwable t) {
            Log.add("debug: listen not allowed - " + Log.describe(t));
            app.debugStartFailed(Log.describe(t));
        }
    }

    public void stop() {
        running = false;
        if (pusher != null) {
            pusher.stop();
        }
        if (ssc != null) {
            try {
                ssc.close();
            } catch (IOException e) {
            }
            ssc = null;
        }
        Log.add("debug: stopped");
    }

    /** Accept loop. */
    public void run() {
        while (running) {
            try {
                StreamConnection client = ssc.acceptAndOpen();
                if (activeHandlers >= 3) {
                    try {
                        client.close();
                    } catch (IOException e) {
                    }
                    continue;
                }
                activeHandlers++;
                Thread t = new Thread(new Handler(this, client));
                t.start();
            } catch (IOException e) {
                if (!running) {
                    break;
                }
                Log.add("debug: accept failed - " + Log.describe(e));
                try {
                    Thread.sleep(500);
                } catch (InterruptedException ie) {
                    break;
                }
            } catch (Throwable t) {
                if (!running) {
                    break;
                }
                Log.add("debug: accept error - " + Log.describe(t));
            }
        }
    }

    private void handlerDone() {
        activeHandlers--;
    }

    // ------------------------------------------------------------------
    // Per-connection handler
    // ------------------------------------------------------------------

    private static class Handler implements Runnable {
        private DebugServer server;
        private StreamConnection client;

        Handler(DebugServer server, StreamConnection client) {
            this.server = server;
            this.client = client;
        }

        public void run() {
            try {
                InputStream in = client.openInputStream();
                String path = readRequestPath(in);
                OutputStream out = client.openOutputStream();

                if (path.startsWith("/tail")) {
                    streamTail(server.app, out);
                } else {
                    writeStatusPage(server.app, out);
                }
            } catch (IOException e) {
                // client disconnected mid-stream; fine
            } catch (Throwable t) {
                Log.add("debug: handler error - " + Log.describe(t));
            } finally {
                // every path must close the socket — a leaked
                // connection can wedge SE's profile
                try {
                    client.close();
                } catch (Throwable t) {
                }
                server.handlerDone();
            }
        }

        /** Reads the first line ("GET /path HTTP/1.1") and returns the path. */
        private static String readRequestPath(InputStream in) throws IOException {
            StringBuffer line = new StringBuffer();
            int b;
            int read = 0;
            while (read < 256) {
                b = in.read();
                if (b == -1) {
                    break;
                }
                read++;
                if (b == '\n') {
                    break;
                }
                if (b != '\r') {
                    line.append((char) b);
                }
            }
            String req = line.toString();
            if (req.startsWith("GET ")) {
                int sp = req.indexOf(' ', 4);
                if (sp > 4) {
                    return req.substring(4, sp);
                }
                return req.substring(4);
            }
            return "/";
        }
    }

    // ------------------------------------------------------------------
    // Push channel: POST log deltas to serve.py on the Mac
    // ------------------------------------------------------------------

    private static class Pusher implements Runnable {
        private ElmUploader app;
        private volatile boolean running = true;
        private int lastSeq;
        private boolean loggedFailure;

        Pusher(ElmUploader app) {
            this.app = app;
        }

        void stop() {
            running = false;
        }

        public void run() {
            int start = Log.newestSeq() - 30;   // include a little history
            if (start < 0) start = 0;
            lastSeq = start;

            while (running) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
                if (!running) {
                    return;
                }
                String url = reportUrl(app.getPushUrl());
                if (url == null) {
                    if (!loggedFailure) {
                        Log.add("debug: push disabled (no HTTP URL set)");
                        loggedFailure = true;
                    }
                    continue;
                }
                StringBuffer chunk = new StringBuffer(2048);
                lastSeq = Log.appendSince(lastSeq, chunk);
                if (chunk.length() == 0) {
                    continue;
                }
                try {
                    post(url, chunk.toString());
                    loggedFailure = false;
                } catch (Throwable t) {
                    if (!loggedFailure) {
                        Log.add("debug: push failed - " + Log.describe(t));
                        loggedFailure = true;
                    }
                }
            }
        }

        /** http://host:port/upload -> http://host:port/report */
        private static String reportUrl(String url) {
            if (url == null || url.length() < 8) return null;
            int scheme = url.indexOf("://");
            if (scheme < 0) return null;
            int path = url.indexOf('/', scheme + 3);
            String base = path < 0 ? url : url.substring(0, path);
            return base + "/report";
        }

        private static void post(String url, String body) throws IOException {
            HttpConnection http = null;
            OutputStream out = null;
            try {
                http = (HttpConnection) Connector.open(url);
                http.setRequestMethod(HttpConnection.POST);
                byte[] data = body.getBytes();
                http.setRequestProperty("Content-Type", "text/plain");
                http.setRequestProperty("Content-Length",
                        String.valueOf(data.length));
                out = http.openOutputStream();
                out.write(data);
                out.flush();
                int rc = http.getResponseCode();
                if (rc < 200 || rc >= 300) {
                    throw new IOException("report HTTP " + String.valueOf(rc));
                }
            } finally {
                if (out != null) {
                    try {
                        out.close();
                    } catch (IOException e) {
                    }
                }
                if (http != null) {
                    try {
                        http.close();
                    } catch (IOException e) {
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Responses
    // ------------------------------------------------------------------

    private static void writeStatusPage(ElmUploader app, OutputStream out)
            throws IOException {
        StringBuffer body = new StringBuffer(4096);
        buildStatusBody(app, body);
        writeHttpHeader(out, body.length());
        out.write(body.toString().getBytes());
        out.flush();
    }

    private static void buildStatusBody(ElmUploader app, StringBuffer body) {
        ServerCfg cfg = app.getServerCfg();
        body.append("Elm Uploader v").append(app.getVersion()).append('\n');
        if (cfg != null) {
            body.append("config: ").append(cfg.describe()).append('\n');
            body.append("auth: uid ").append(String.valueOf(cfg.uid))
                    .append(", gid ").append(String.valueOf(cfg.gid))
                    .append(", name ").append(cfg.authName).append('\n');
            body.append("auto: upload-on-start ").append(cfg.autoUpload ? "on" : "off")
                    .append(", interval ").append(String.valueOf(cfg.autoHours))
                    .append("h").append('\n');
        }
        body.append("files: ").append(String.valueOf(app.getPaths().size()))
                .append(" on card, ")
                .append(String.valueOf(app.getSent().size()))
                .append(" sent markers").append('\n');
        Runtime rt = Runtime.getRuntime();
        body.append("heap: free ").append(String.valueOf(rt.freeMemory()))
                .append(" / total ").append(String.valueOf(rt.totalMemory()))
                .append('\n');
        body.append('\n').append("--- log ---").append('\n');
        Log.dumpInto(body);
    }

    private static void writeHttpHeader(OutputStream out, int length)
            throws IOException {
        StringBuffer h = new StringBuffer();
        h.append("HTTP/1.0 200 OK\r\n");
        h.append("Content-Type: text/plain; charset=utf-8\r\n");
        if (length >= 0) {
            h.append("Content-Length: ");
            h.append(String.valueOf(length));
            h.append("\r\n");
        }
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes());
    }

    /** Status page first, then new log lines forever (until client quits). */
    private static void streamTail(ElmUploader app, OutputStream out)
            throws IOException {
        StringBuffer head = new StringBuffer(4096);
        buildStatusBody(app, head);
        writeHttpHeader(out, -1);   // streaming: no length
        out.write(head.toString().getBytes());
        out.write("--- live tail (ctrl-c to stop) ---\n".getBytes());
        out.flush();

        int lastSeq = Log.newestSeq();
        while (true) {
            StringBuffer chunk = new StringBuffer(1024);
            int seq = Log.appendSince(lastSeq, chunk);
            if (chunk.length() > 0) {
                out.write(chunk.toString().getBytes());
                out.flush();
            }
            lastSeq = seq;
            try {
                Thread.sleep(700);
            } catch (InterruptedException e) {
                return;
            }
        }
    }
}
