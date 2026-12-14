import java.util.Hashtable;
import java.util.Vector;

import javax.microedition.io.PushRegistry;
import javax.microedition.lcdui.Alert;
import javax.microedition.lcdui.AlertType;
import javax.microedition.lcdui.Choice;
import javax.microedition.lcdui.ChoiceGroup;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.Gauge;
import javax.microedition.lcdui.StringItem;
import javax.microedition.lcdui.TextField;
import javax.microedition.midlet.MIDlet;
import javax.microedition.midlet.MIDletStateChangeException;
import javax.microedition.rms.RecordEnumeration;
import javax.microedition.rms.RecordStore;
import javax.microedition.rms.RecordStoreException;

/**
 * ElmUploader — push photos from a Sony Ericsson J10i2 (Elm) to an NFS
 * server, using the same wire protocol and YYYY/MM/DD layout as the
 * albumX10 app (Xperia X10 Mini). HTTP upload to serve.py is available
 * as a fallback transport.
 *
 * "Credentials" are AUTH_SYS uid/gid — NFS v3 has no passwords.
 * Auto upload: uploads unsent files whenever the app starts, and (when
 * an interval is configured) PushRegistry.registerAlarm relaunches the
 * app on a timer — the J2ME equivalent of albumX10's AutoUploadService.
 *
 * Built for CLDC 1.1 / MIDP 2.0: no generics, no autoboxing, no
 * enhanced-for; String concatenation compiles to StringBuffer (ECJ -1.4)
 * because the KVM has no StringBuilder.
 */
public class ElmUploader extends MIDlet implements CommandListener {

    private static final String STORE = "ElmUploader";

    // ------------------------------------------------------------------
    // UI
    // ------------------------------------------------------------------

    private ThumbGrid grid;
    private Form settingsForm;
    private ChoiceGroup protocolGroup;
    private TextField hostField;
    private TextField exportField;
    private TextField httpUrlField;
    private TextField uidField;
    private TextField gidField;
    private TextField authNameField;
    private ChoiceGroup autoGroup;
    private TextField autoHoursField;
    private ChoiceGroup debugGroup;
    private TextField debugPortField;
    private Form logForm;
    private Alert testAlert;
    private Display display;

    private Command exitCmd      = new Command("Exit", Command.EXIT, 9);
    private Command uploadCmd    = new Command("Upload", Command.ITEM, 1);
    private Command refreshCmd   = new Command("Rescan", Command.SCREEN, 2);
    private Command settingsCmd  = new Command("Settings", Command.SCREEN, 3);
    private Command saveCmd      = new Command("Save", Command.OK, 1);
    private Command testCmd      = new Command("Test connection", Command.SCREEN, 2);
    private Command backCmd      = new Command("Back", Command.BACK, 3);
    private Command stopCmd      = new Command("Stop", Command.STOP, 1);   // added to the grid only while uploading
    private Command clearSentCmd = new Command("Clear sent list", Command.SCREEN, 4);
    private Command logCmd       = new Command("Log", Command.SCREEN, 5);
    private Command logBackCmd   = new Command("Back", Command.BACK, 1);

    // ------------------------------------------------------------------
    // State
    // ------------------------------------------------------------------

    private boolean initialized = false;
    private volatile boolean busy = false;
    private volatile boolean stopRequested = false;
    private String version = "";

    private ServerCfg cfg;
    private String jadHttpUrl = "";   // JAD Uploader-URL — push fallback
    private DebugServer debugServer;
    private RescanWatcher watcher;
    private Vector paths = new Vector();
    private Vector sent = new Vector();
    private LongList sizes = new LongList();
    private LongList dates = new LongList();
    /** Marker lookup set — rebuilt whenever the sent list changes.
     *  isMarkerSent ran a linear scan per call (4M compares at 2k files);
     *  the Hashtable makes it O(1). */
    private Hashtable sentSet = new Hashtable();

    // ------------------------------------------------------------------
    // MIDlet lifecycle
    // ------------------------------------------------------------------

    protected void startApp() throws MIDletStateChangeException {
        display = Display.getDisplay(this);
        if (!initialized) {
            buildScreens();
            loadConfig();
            ServerCfg.ensureRecordLayout();
            loadSentList();
            initialized = true;
            Log.add("app: started v" + version + ", "
                    + String.valueOf(sent.size()) + " sent markers");
            if (cfg.debug) {
                debugServer = new DebugServer(this);
                debugServer.start(cfg.debugPort);
            }
            if (cfg.autoRescan) {
                watcher = new RescanWatcher(this);
                watcher.start();
            }
        }
        display.setCurrent(grid);
        if (!busy) {
            if (watcher != null && watcher.isRunning() && watcher.hasBaseline()) {
                // cheap resume: count check, full rescan only if changed
                watcher.poke();
            } else {
                startWorker(Worker.SCAN);
            }
        }
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
        stopRequested = true;
        if (grid != null) {
            grid.shutdown();
        }
        if (watcher != null) {
            watcher.stop();
        }
        if (debugServer != null) {
            debugServer.stop();   // release the port before the AMS kills us
        }
    }

    // ------------------------------------------------------------------
    // Setup
    // ------------------------------------------------------------------

    private void buildScreens() {
        version = getAppProperty("MIDlet-Version");
        if (version == null || version.length() == 0) {
            version = "0";
        }

        grid = new ThumbGrid(this);
        grid.addCommand(exitCmd);
        grid.addCommand(uploadCmd);
        grid.addCommand(refreshCmd);
        grid.addCommand(settingsCmd);
        grid.addCommand(logCmd);
        grid.setCommandListener(this);
        grid.setHeaderText("Elm Uploader", "");

        logForm = new Form("Debug log");
        logForm.addCommand(logBackCmd);
        logForm.setCommandListener(this);

        settingsForm = new Form("Server");
        protocolGroup = new ChoiceGroup("Protocol", Choice.POPUP);
        protocolGroup.append("NFS (albumX10 layout)", null);
        protocolGroup.append("HTTP (serve.py)", null);
        hostField = new TextField("NFS host", "", 64, TextField.ANY);
        exportField = new TextField("NFS export path", "", 128, TextField.ANY);
        httpUrlField = new TextField("HTTP URL", "", 160, TextField.URL);
        uidField = new TextField("UID (NFS user id)", "", 10, TextField.NUMERIC);
        gidField = new TextField("GID (NFS group id)", "", 10, TextField.NUMERIC);
        authNameField = new TextField("Auth name", "", 32, TextField.ANY);
        autoGroup = new ChoiceGroup("Auto upload", Choice.MULTIPLE);
        autoGroup.append("Upload automatically on start", null);
        autoGroup.append("Rescan when new photos appear", null);
        autoHoursField = new TextField("Wake interval (hours, 0=off)",
                "", 4, TextField.NUMERIC);
        debugGroup = new ChoiceGroup("Debug", Choice.MULTIPLE);
        debugGroup.append("Debug mode (HTTP server on LAN)", null);
        debugPortField = new TextField("Debug port", "", 6, TextField.NUMERIC);
        settingsForm.append(protocolGroup);
        settingsForm.append(hostField);
        settingsForm.append(exportField);
        settingsForm.append(httpUrlField);
        settingsForm.append(uidField);
        settingsForm.append(gidField);
        settingsForm.append(authNameField);
        settingsForm.append(autoGroup);
        settingsForm.append(autoHoursField);
        settingsForm.append(debugGroup);
        settingsForm.append(debugPortField);
        settingsForm.append(new StringItem("Version ", "v" + version));
        settingsForm.addCommand(saveCmd);
        settingsForm.addCommand(testCmd);
        settingsForm.addCommand(backCmd);
        settingsForm.addCommand(clearSentCmd);
        settingsForm.setCommandListener(this);

        // No separate upload screen: uploads run "minimized" — progress
        // goes to the header, a Stop command appears on the grid only
        // while a transfer is active, and the grid stays browsable.
    }

    private void loadConfig() {
        String jadUrl = getAppProperty("Uploader-URL");
        if (jadUrl != null && jadUrl.length() > 0) {
            jadHttpUrl = jadUrl;
        }
        cfg = ServerCfg.load();
        if (cfg == null) {
            cfg = new ServerCfg();
            String type = getAppProperty("Uploader-Type");
            if (type != null && "http".equals(type)) {
                cfg.type = ServerCfg.TYPE_HTTP;
            } else {
                cfg.type = ServerCfg.TYPE_NFS;
            }
            String host = getAppProperty("Uploader-Host");
            if (host != null && host.length() > 0) {
                cfg.host = host;
            }
            String exportPath = getAppProperty("Uploader-Export");
            if (exportPath != null && exportPath.length() > 0) {
                cfg.exportPath = exportPath;
            }
            if (jadHttpUrl.length() > 0) {
                cfg.httpUrl = jadHttpUrl;
            }
        }
    }

    /** Where the debug push sends logs: the saved HTTP URL, or the JAD's. */
    String getPushUrl() {
        if (cfg != null && cfg.httpUrl != null && cfg.httpUrl.length() > 0) {
            return cfg.httpUrl;
        }
        return jadHttpUrl;
    }

    // ------------------------------------------------------------------
    // RMS: record 1 (lowest ID) is the server config; every record after
    // it holds a CHUNK of sent markers. Chunking matters now that there
    // is no file cap — several thousand markers in one record would
    // exceed the per-record size limit on SE and be lost silently.
    // ------------------------------------------------------------------

    private static final int MARKERS_PER_RECORD = 100;

    private void loadSentList() {
        sent.removeAllElements();
        sentSet.clear();
        RecordStore rs = null;
        RecordEnumeration en = null;
        try {
            rs = RecordStore.openRecordStore(STORE, true);
            en = rs.enumerateRecords(null, null, false);
            while (en.hasNextElement()) {
                int id = en.nextRecordId();
                if (id == 1) {
                    continue;               // record 1 = the config
                }
                byte[] data = rs.getRecord(id);
                if (data != null && data.length > 0) {
                    splitInto(new String(data), '\n', sent);
                }
            }
        } catch (RecordStoreException e) {
        } finally {
            if (en != null) {
                en.destroy();
            }
            closeQuietly(rs);
        }
        rebuildSentSet();
    }

    /** Mirrors the sent Vector into the O(1) lookup set. */
    private void rebuildSentSet() {
        sentSet.clear();
        for (int i = 0; i < sent.size(); i++) {
            sentSet.put(sent.elementAt(i), Boolean.TRUE);
        }
    }

    private void saveSentList() {
        RecordStore rs = null;
        try {
            rs = RecordStore.openRecordStore(STORE, true);
            while (rs.getNumRecords() < 1) {
                rs.addRecord(new byte[0], 0, 0);
            }

            // write the NEW marker chunks FIRST, then delete the old
            // records — a crash mid-save must never lose the sent list
            // (the old delete-then-write order could wipe everything)
            int n = sent.size();
            LongList newIds = new LongList();
            StringBuffer sb = new StringBuffer(2048);
            for (int i = 0; i < n; i++) {
                sb.append((String) sent.elementAt(i));
                if ((i + 1) % MARKERS_PER_RECORD != 0 && i < n - 1) {
                    sb.append('\n');
                }
                if ((i + 1) % MARKERS_PER_RECORD == 0 || i == n - 1) {
                    byte[] data = sb.toString().getBytes();
                    newIds.add(rs.addRecord(data, 0, data.length));
                    sb = new StringBuffer(2048);
                }
            }

            // delete every OLD record (config + the chunks just written stay)
            LongList ids = new LongList();
            RecordEnumeration en = rs.enumerateRecords(null, null, false);
            try {
                while (en.hasNextElement()) {
                    long id = en.nextRecordId();
                    if (id != 1 && !containsLong(newIds, id)) {
                        ids.add(id);
                    }
                }
            } finally {
                en.destroy();
            }
            for (int i = 0; i < ids.size(); i++) {
                try {
                    rs.deleteRecord((int) ids.get(i));
                } catch (RecordStoreException e) {
                }
            }
        } catch (RecordStoreException e) {
            Log.add("rms: save markers failed - " + Log.describe(e));
        } finally {
            closeQuietly(rs);
        }
    }

    private static boolean containsLong(LongList list, long v) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == v) {
                return true;
            }
        }
        return false;
    }

    private void closeQuietly(RecordStore rs) {
        if (rs != null) {
            try {
                rs.closeRecordStore();
            } catch (RecordStoreException e) {
            }
        }
    }

    private static void splitInto(String s, char sep, Vector out) {
        int start = 0;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            if (s.charAt(i) == sep) {
                if (i > start) {
                    out.addElement(s.substring(start, i));
                }
                start = i + 1;
            }
        }
        if (start < len) {
            out.addElement(s.substring(start));
        }
    }

    // ------------------------------------------------------------------
    // Command handling
    // ------------------------------------------------------------------

    public void commandAction(Command c, Displayable d) {
        try {
            handleCommand(c, d);
        } catch (Throwable t) {
            // a UI-thread Error used to abort silently ("nothing happens")
            Log.add("ui: command error (" + c.getLabel() + ") - "
                    + Log.describe(t));
            busy = false;
        }
    }

    private void handleCommand(Command c, Displayable d) {
        if (d == grid) {
            if (c == exitCmd) {
                stopRequested = true;
                notifyDestroyed();
            } else if (c == refreshCmd) {
                startWorker(Worker.SCAN);
            } else if (c == uploadCmd) {
                startWorker(Worker.UPLOAD);
            } else if (c == stopCmd) {
                stopRequested = true;
                headerStatus("stopping…");
            } else if (c == settingsCmd) {
                showSettings();
            } else if (c == logCmd) {
                showLog();
            }
        } else if (d == logForm) {
            if (c == logBackCmd) {
                display.setCurrent(grid);
            }
        } else if (d == settingsForm) {
            if (c == saveCmd) {
                saveSettings();
                display.setCurrent(grid);
            } else if (c == testCmd) {
                saveSettings();
                startWorker(Worker.TEST);
            } else if (c == backCmd) {
                display.setCurrent(grid);
            } else if (c == clearSentCmd) {
                sent.removeAllElements();
                rebuildSentSet();
                saveSentList();
                startWorker(Worker.SCAN);
                display.setCurrent(grid);
                showAlert(grid, "Sent list cleared",
                        "All files will upload again.", false);
            }
        }
    }

    private void showSettings() {
        protocolGroup.setSelectedIndex(cfg.isNfs() ? 0 : 1, true);
        hostField.setString(cfg.host);
        exportField.setString(cfg.exportPath);
        httpUrlField.setString(cfg.httpUrl);
        uidField.setString(String.valueOf(cfg.uid));
        gidField.setString(String.valueOf(cfg.gid));
        authNameField.setString(cfg.authName);
        autoGroup.setSelectedIndex(0, cfg.autoUpload);
        autoGroup.setSelectedIndex(1, cfg.autoRescan);
        autoHoursField.setString(String.valueOf(cfg.autoHours));
        debugGroup.setSelectedIndex(0, cfg.debug);
        debugPortField.setString(String.valueOf(cfg.debugPort));
        display.setCurrent(settingsForm);
    }

    private void saveSettings() {
        cfg.type = protocolGroup.getSelectedIndex() == 1
                ? ServerCfg.TYPE_HTTP : ServerCfg.TYPE_NFS;
        cfg.host = hostField.getString().trim();
        cfg.exportPath = exportField.getString().trim();
        cfg.httpUrl = httpUrlField.getString().trim();
        if (cfg.exportPath.length() > 0 && !cfg.exportPath.startsWith("/")) {
            cfg.exportPath = "/" + cfg.exportPath;
        }
        cfg.uid = parseInt(uidField.getString(), cfg.uid);
        cfg.gid = parseInt(gidField.getString(), cfg.gid);
        String authName = authNameField.getString().trim();
        if (authName.length() > 0) {
            cfg.authName = authName;
        }
        cfg.autoUpload = autoGroup.isSelected(0);
        cfg.autoRescan = autoGroup.isSelected(1);
        cfg.autoHours = parseInt(autoHoursField.getString(), 0);
        if (cfg.autoHours < 0) {
            cfg.autoHours = 0;
        }
        cfg.debug = debugGroup.isSelected(0);
        cfg.debugPort = parseInt(debugPortField.getString(), 8081);
        if (cfg.debugPort <= 0) {
            cfg.debugPort = 8081;
        }
        cfg.save();
        scheduleAlarm();

        if (cfg.debug && (debugServer == null || !debugServer.isRunning())) {
            debugServer = new DebugServer(this);
            debugServer.start(cfg.debugPort);
        } else if (!cfg.debug && debugServer != null && debugServer.isRunning()) {
            debugServer.stop();
        }

        if (cfg.autoRescan && (watcher == null || !watcher.isRunning())) {
            watcher = new RescanWatcher(this);
            watcher.start();
        } else if (!cfg.autoRescan && watcher != null && watcher.isRunning()) {
            watcher.stop();
        }
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** On-device log viewer — works with or without any network. */
    private void showLog() {
        StringBuffer sb = new StringBuffer(8192);
        Log.dumpTail(sb, 200);
        logForm.deleteAll();
        logForm.append(new StringItem(null, sb.toString()));
        display.setCurrent(logForm);
    }

    private void showAlert(Displayable next, String title, String text,
                           boolean isError) {
        Alert a = new Alert(title);
        a.setString(text);
        a.setType(isError ? AlertType.ERROR : AlertType.INFO);
        a.setTimeout(Alert.FOREVER);
        display.setCurrent(a, next);
    }

    // ------------------------------------------------------------------
    // Auto upload: PushRegistry alarm chain
    // ------------------------------------------------------------------

    /**
     * Registers (or re-registers) the wake-up alarm. The AMS launches the
     * MIDlet at the given time; with autoUpload enabled it then scans and
     * uploads unsent files on its own. Registering a new alarm replaces
     * the previous one, so this doubles as "cancel" when disabled.
     */
    private boolean alarmSupported = true;   // this KVM throws bare Errors
    private boolean alarmSet = false;        // only cancel what we registered

    private void scheduleAlarm() {
        if (!alarmSupported) {
            return;
        }
        String cls = getClass().getName();
        try {
            if (cfg.autoUpload && cfg.autoHours > 0) {
                long when = System.currentTimeMillis() + cfg.autoHours * 3600000L;
                try {
                    PushRegistry.registerAlarm(cls, when);
                    alarmSet = true;
                } catch (SecurityException e) {
                    alarmSupported = false;
                    Log.add("alarm: not permitted - " + Log.describe(e));
                    showAlert(grid, "Auto start refused",
                            "The phone denied automatic start permission.\n"
                            + "Auto upload runs only when you open the app.", false);
                } catch (Throwable t) {
                    // firmware rejects alarms entirely — detect once, stop
                    // hammering the AMS after every upload
                    alarmSupported = false;
                    Log.add("alarm: register failed - " + Log.describe(t));
                }
            } else if (alarmSet) {
                alarmSet = false;
                try {
                    PushRegistry.registerAlarm(cls, 0L);      // cancel
                } catch (Throwable t) {
                    // some firmwares reject 0 — push it far into the future
                    try {
                        PushRegistry.registerAlarm(cls,
                                System.currentTimeMillis() + 315360000000L);
                    } catch (Throwable ignored) {
                        Log.add("alarm: cancel failed - " + Log.describe(t));
                    }
                }
            }
        } catch (Throwable tOuter) {
            alarmSupported = false;
            Log.add("alarm: error - " + Log.describe(tOuter));
        }
    }

    // ------------------------------------------------------------------
    // Worker control + callbacks (invoked from the worker thread)
    // ------------------------------------------------------------------

    private void startWorker(int mode) {
        if (busy) {
            return;
        }
        if ((mode == Worker.UPLOAD || mode == Worker.TEST)
                && (cfg == null || !cfg.isValid())) {
            showAlert(grid, "No server configured",
                    "Set host and export path in Settings first.", true);
            return;
        }
        stopRequested = false;
        busy = true;
        if (mode == Worker.TEST) {
            testStarting();
        }
        try {
            Thread t = new Thread(new Worker(this, mode));
            t.start();
        } catch (Throwable t) {
            Log.add("worker: could not start - " + Log.describe(t));
            busy = false;
        }
    }

    void gridReady() {
        // phase 1 of the scan is done — the grid is usable (mtime order);
        // the EXIF pass is still running, keep buttons blocked via busy
    }

    /** Transient progress line in the header — replaces the title while
     *  the app is busy (scanning, reading dates, uploading). Null = idle. */
    void headerStatus(final String msg) {
        runUi(new Runnable() {
            public void run() {
                grid.setHeaderText("Elm Uploader", msg != null ? msg : "");
            }
        });
    }

    void scanFinished() {
        runUi(new Runnable() {
            public void run() {
                busy = false;
                // auto upload (everything unsent — NOT selection-bound)
                if (cfg.autoUpload && cfg.isValid() && unsentCount() > 0) {
                    startWorker(Worker.UPLOAD_ALL);
                }
            }
        });
    }

    /** Auto upload with nothing to do — silent, no alert. */
    void autoDone() {
        forceIdle();
    }

    /**
     * Every unsent file index (by sent markers) — used by auto upload.
     * The manual Upload button uses selectedFiles() instead.
     */
    int[] allUnsentIndices() {
        int total = 0;
        for (int i = 0; i < paths.size(); i++) {
            if (!isMarkerSent(markerFor(i))) {
                total++;
            }
        }
        int[] all = new int[total];
        int k = 0;
        for (int i = 0; i < paths.size(); i++) {
            if (!isMarkerSent(markerFor(i))) {
                if (k < total) {
                    all[k] = i;
                    k++;
                }
            }
        }
        return all;
    }

    /**
     * Unconditional idle — called after a worker fatal so the buttons
     * always recover even if the alert itself can't be shown.
     */
    void forceIdle() {
        busy = false;
    }

    /**
     * Marshals a runnable to the event thread; a KVM Error thrown inside
     * is logged and the app recovers instead of crashing the event loop.
     * Every worker->UI hop in this class goes through here.
     */
    private void runUi(final Runnable r) {
        display.callSerially(new Runnable() {
            public void run() {
                try {
                    r.run();
                } catch (Throwable t) {
                    Log.add("ui: " + Log.describe(t));
                    busy = false;
                }
            }
        });
    }

    /**
     * Worker died unexpectedly: preserve what it accomplished (markers),
     * restore the UI, and say so. Never leaves busy stuck or a progress
     * header frozen.
     */
    void workerDied(final int mode, final String what) {
        forceIdle();
        try {
            saveSentList();
            grid.refreshSent(computeSentFlags());
            grid.removeCommand(stopCmd);
        } catch (Throwable t) {
            Log.add("workerDied cleanup - " + Log.describe(t));
        }
        runUi(new Runnable() {
            public void run() {
                grid.setUploadProgress(-1);
                grid.setHeaderText("Elm Uploader", "");
                showAlert(grid, "Internal error",
                        "Mode " + String.valueOf(mode) + " stopped: " + what
                        + "\nProgress was saved where possible."
                        + "\nOpen Log from the menu for details.", true);
            }
        });
    }

    /** DebugServer could not start — say so on screen, details in the log. */
    void debugStartFailed(final String reason) {
        runUi(new Runnable() {
            public void run() {
                showAlert(grid, "Debug server failed",
                        "Could not listen on the port:\n" + reason
                        + "\n\nOpen Log from the menu for details."
                        + "\nLog push to the Mac may still work.",
                        false);
            }
        });
    }

    /** Upload pressed with nothing marked — hint instead of a no-op batch. */
    void nothingSelected() {
        forceIdle();
        runUi(new Runnable() {
            public void run() {
                showAlert(grid, "Nothing selected",
                        "Mark photos with OK (joystick press), then Upload."
                        + "\n\nBulk sync happens automatically on start"
                        + " (Settings: Auto upload).", false);
            }
        });
    }

    void uploadStarting(final int count) {
        runUi(new Runnable() {
            public void run() {
                grid.addCommand(stopCmd);   // available while a transfer runs
                grid.setUploadProgress(0);
                grid.setHeaderText("Elm Uploader",
                        "uploading 0/" + String.valueOf(count));
            }
        });
    }

    void uploadProgress(final int fileIndex, final int fileCount,
                        final String name, final int percent,
                        final long bytes, final long totalBytes) {
        runUi(new Runnable() {
            public void run() {
                grid.setUploadProgress(percent);
                grid.setHeaderText("Elm Uploader",
                        "uploading " + String.valueOf(fileIndex + 1) + "/"
                        + String.valueOf(fileCount) + ": " + name);
            }
        });
    }

    void uploadFinished(final int ok, final int failed, final int skipped,
                        final boolean stopped, final String error,
                        final boolean quiet) {
        forceIdle();
        runUi(new Runnable() {
            public void run() {
                saveSentList();
                grid.refreshSent(computeSentFlags());
                grid.clearSelection();
                grid.removeCommand(stopCmd);
                grid.setUploadProgress(-1);
                grid.setHeaderText("Elm Uploader", "");
                // Manual uploads always report; auto-syncs stay quiet
                // unless something failed.
                if (!quiet || failed > 0) {
                    String msg = "Sent: " + ok + "\nFailed: " + failed
                            + "\nSkipped: " + skipped;
                    if (stopped) {
                        msg = msg + "\n(stopped)";
                    }
                    if (error != null && error.length() > 0) {
                        msg = msg + "\n" + error;
                    }
                    showAlert(grid, "Upload finished", msg, failed > 0);
                }
                scheduleAlarm();   // re-chain the wake-up for the next interval
            }
        });
    }

    /**
     * Modal "Testing…" screen shown immediately — the socket watchdog
     * bounds the wait, but an unreachable address can still take a while
     * at the TCP layer, and the user must always see that something is
     * happening.
     */
    private void testStarting() {
        try {
            testAlert = new Alert("Test connection");
            String target = cfg != null ? cfg.describe() : "";
            testAlert.setString("Connecting to " + target + "…\n"
                    + "An unreachable host can take up to a minute to fail.");
            Gauge spinner = new Gauge(null, false, Gauge.INDEFINITE,
                    Gauge.CONTINUOUS_RUNNING);
            testAlert.setIndicator(spinner);
            testAlert.setTimeout(Alert.FOREVER);
            display.setCurrent(testAlert);
        } catch (Throwable t) {
            // never let the UI thread wedge busy=true — that made every
            // later button press silently do nothing
            Log.add("test: could not show testing screen - " + Log.describe(t));
            busy = false;
        }
    }

    /** Live progress text inside the Testing alert. */
    void testStep(final String msg) {
        runUi(new Runnable() {
            public void run() {
                if (testAlert != null) {
                    testAlert.setString(msg);
                }
            }
        });
    }

    void testFinished(final String msg, final boolean ok) {
        forceIdle();
        runUi(new Runnable() {
            public void run() {
                testAlert = null;
                showAlert(settingsForm, ok ? "Connection OK" : "Connection failed",
                          msg, !ok);
            }
        });
    }

    private boolean[] computeSentFlags() {
        boolean[] flags = new boolean[paths.size()];
        for (int i = 0; i < paths.size(); i++) {
            flags[i] = isMarkerSent(markerFor(i));
        }
        return flags;
    }

    private int unsentCount() {
        int n = 0;
        for (int i = 0; i < paths.size(); i++) {
            if (!isMarkerSent(markerFor(i))) {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------
    // Accessors used by the Worker / grid
    // ------------------------------------------------------------------

    Vector getPaths() {
        return paths;
    }

    Vector getSent() {
        return sent;
    }

    /** Worker adds an earned marker — keeps the O(1) lookup set in sync. */
    void addSentMarker(String marker) {
        sent.addElement(marker);
        sentSet.put(marker, Boolean.TRUE);
    }

    LongList getSizes() {
        return sizes;
    }

    LongList getDates() {
        return dates;
    }

    ServerCfg getServerCfg() {
        return cfg;
    }

    String getVersion() {
        return version;
    }

    ThumbGrid getGrid() {
        return grid;
    }

    boolean isStopRequested() {
        return stopRequested;
    }

    boolean isBusy() {
        return busy;
    }

    /** Called by RescanWatcher when the image count changed. */
    void requestRescan() {
        runUi(new Runnable() {
            public void run() {
                startWorker(Worker.SCAN);
            }
        });
    }

    /** Called by the Worker after each scan: updates the watcher's
     *  baseline, and disables it when the scan hit the memory wall
     *  (otherwise it would re-trigger endless rescans). */
    void setWatchBaseline(int n, boolean capped) {
        if (watcher == null) {
            return;
        }
        if (capped) {
            if (watcher.isRunning()) {
                watcher.stop();
                Log.add("watch: disabled (scan hit the memory limit)");
            }
        } else {
            watcher.setBaseline(n);
        }
    }

    boolean isMarkerSent(String marker) {
        // O(1) via the lookup set (rebuilt on load/save; markers are
        // only added by the worker between those points)
        return sentSet.containsKey(marker);
    }

    /**
     * Files ticked on the grid — the Upload button is a targeted tool;
     * bulk sync is auto-upload's job (runs on every app start).
     */
    int[] selectedFiles() {
        return grid.getSelectedIndices();
    }

    private String markerFor(int pathIndex) {
        String path = (String) paths.elementAt(pathIndex);
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name + "|" + String.valueOf(sizes.get(pathIndex));
    }
}
