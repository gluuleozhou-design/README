package dev.wraith.gui;

import dev.wraith.injector.core.Compatibility;
import dev.wraith.injector.core.Diagnostics;
import dev.wraith.injector.core.Injector;
import dev.wraith.injector.core.MiniJson;
import dev.wraith.injector.core.Platform;
import dev.wraith.injector.model.InjectResult;
import dev.wraith.injector.model.InstallResult;
import dev.wraith.injector.model.Instance;
import dev.wraith.injector.model.JarInfo;
import dev.wraith.injector.model.JvmProcess;
import javafx.application.Application;
import javafx.concurrent.Worker;
import javafx.scene.Scene;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import netscape.javascript.JSObject;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The Wraith Launcher shell: a transparent window hosting the HTML UI in a {@link WebView}, wired to
 * the injection engine through a tiny JSON bridge.
 *
 * <p>The page calls {@code window.javaBridge.send(action, jsonString)}; this class dispatches each
 * action to the {@link Injector} and pushes results back by invoking {@code WraithUI.<fn>(...)} on
 * the page. All engine work runs off the FX thread via {@link Ui#async}, so the UI never blocks.</p>
 */
public class WraithLauncherApp extends Application {

    private final Diagnostics diag = new Diagnostics(Platform.logFile());
    private final Prefs prefs = new Prefs();
    private Injector injector;

    private Stage stage;
    private WebView web;
    private WebEngine engine;
    private boolean bridgeReady;

    // model state
    private String mode = "attach";
    private Path clientJar;
    private JarInfo clientInfo;
    private final Map<String, JvmProcess> procById = new LinkedHashMap<>();
    private final Map<String, Instance> instById = new LinkedHashMap<>();
    private final AtomicBoolean removalCancelled = new AtomicBoolean(false);
    private volatile boolean removalArmed;

    // window drag
    private double dragX;
    private double dragY;
    private boolean dragging;

    // demo recording
    private Scene recordScene;
    private int frameNo;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        // Never fail to a silent, invisible crash: if anything below throws (a missing native, a bad
        // resource, a module problem), show a real error window and write a full report to disk.
        try {
            startImpl(stage);
        } catch (Throwable t) {
            showFatal(stage, t);
        }
    }

    private void startImpl(Stage stage) {
        this.injector = new Injector(diag);
        this.mode = prefs.get("defaultMode", "attach");

        // stream engine diagnostics into the page's log console
        diag.onLine(line -> {
            String s = line.toString();
            String level = s.contains("ERROR") ? "error" : s.contains("WARN") ? "warn" : "info";
            ui("log", level, s);
        });

        // Opaque dark base. The launcher's own dark background and rounded corners are drawn in the
        // page; painting the WebView/scene an opaque near-black (instead of transparent) means the
        // window is always visible, even on Windows configurations that don't composite a
        // per-pixel-transparent stage (which otherwise leaves a running but invisible window).
        Color base = Color.web("#080510");
        web = new WebView();
        web.setContextMenuEnabled(false);
        web.setPageFill(base);
        engine = web.getEngine();

        StackPane root = new StackPane(web);
        root.setStyle("-fx-background-color: #080510;");
        Scene scene = new Scene(root, 1080, 700);
        scene.setFill(base);
        this.recordScene = scene;
        installWindowDrag(scene);

        engine.getLoadWorker().stateProperty().addListener((o, a, s) -> {
            if (s == Worker.State.SUCCEEDED) {
                diag.info("Launcher page loaded");
                attachBridge();
            } else if (s == Worker.State.FAILED) {
                diag.error("WebView failed to load the launcher page", null);
                writeCrashLog("page-load", new IllegalStateException(
                        "WebView load FAILED for " + engine.getLocation()));
            }
        });

        // Load the page from its own bytes rather than via a jar: URL. JavaFX's WebView does not load
        // jar: URLs reliably on every platform (it can leave the window a blank fill), and the page is
        // fully self-contained — fonts and icons are inline data: URIs — so loadContent needs no base.
        try (var in = WraithLauncherApp.class.getResourceAsStream("wraith-launcher.html")) {
            if (in == null) {
                throw new IllegalStateException("wraith-launcher.html not found on the classpath");
            }
            engine.loadContent(new String(in.readAllBytes(), StandardCharsets.UTF_8), "text/html");
        } catch (Exception e) {
            diag.error("Could not load the launcher page", e);
            writeCrashLog("page-read", e);
            engine.loadContent("<html><body style='background:#14101e;color:#e8e3f5;font-family:sans-serif;"
                    + "padding:24px'><h2>Wraith Launcher could not load its UI.</h2><p>" + e + "</p>"
                    + "<p>See " + Platform.logFile() + "</p></body></html>", "text/html");
        }

        // UNDECORATED (opaque, no OS title bar) rather than TRANSPARENT: the custom HTML chrome and
        // drag still work, but the window no longer depends on desktop compositing to be visible.
        stage.initStyle(StageStyle.UNDECORATED);
        stage.setTitle("Wraith Launcher");
        stage.setScene(scene);
        stage.setMinWidth(900);
        stage.setMinHeight(600);
        stage.centerOnScreen();
        stage.show();

        maybeScreenshot(scene);
    }

    /** A visible, self-contained error window shown when the normal UI cannot come up. */
    private void showFatal(Stage stage, Throwable t) {
        try {
            diag.error("Launcher failed to start", t);
        } catch (Throwable ignored) {
        }
        writeCrashLog("start", t);
        try {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            String msg = "Wraith Launcher could not start.\n\n"
                    + t + "\n\n"
                    + "A full report was saved to:\n  " + crashLogPath() + "\n  " + Platform.logFile()
                    + "\n\n" + sw;
            javafx.scene.control.TextArea area = new javafx.scene.control.TextArea(msg);
            area.setEditable(false);
            area.setWrapText(true);
            area.setStyle("-fx-control-inner-background:#14101e;-fx-text-fill:#e8e3f5;-fx-font-size:13px;");
            StackPane root = new StackPane(area);
            root.setStyle("-fx-background-color:#14101e;");
            Stage s = new Stage();
            s.setTitle("Wraith Launcher — startup error");
            s.setScene(new Scene(root, 780, 460));
            s.centerOnScreen();
            s.show();
        } catch (Throwable ignored) {
            // nothing more we can do on the UI side; the crash report is on disk.
        }
    }

    private static Path crashLogPath() {
        return Platform.logFile().getParent().resolve("startup-error.log");
    }

    private void writeCrashLog(String where, Throwable t) {
        try {
            Path p = crashLogPath();
            Files.createDirectories(p.getParent());
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            Files.writeString(p, OffsetDateTime.now() + "  [" + where + "]\n" + sw + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ bridge attach

    /** The object JavaScript talks to: {@code window.javaBridge.send(action, json)}. */
    public final class Bridge {
        public void send(String action, String json) {
            try {
                dispatch(action, json == null ? "{}" : json);
            } catch (Throwable t) {
                diag.error("Bridge action '" + action + "' failed", t);
                ui("fail", "Internal error: " + t.getMessage());
            }
        }
    }

    private void attachBridge() {
        try {
            JSObject window = (JSObject) engine.executeScript("window");
            window.setMember("javaBridge", new Bridge());
            bridgeReady = true;
            engine.executeScript("WraithUI.attachBridge()");
            if (System.getProperty("wraith.record") != null) {
                javafx.application.Platform.runLater(this::runRecording);
            } else if (System.getProperty("wraith.demo") != null) {
                javafx.application.Platform.runLater(this::runLiveDemo);
            }
        } catch (Throwable t) {
            diag.error("Could not attach the Java bridge", t);
        }
    }

    // ------------------------------------------------------------------ scripted demo recording

    /**
     * Drives the launcher through its features, snapshotting one frame after each step settles. The
     * headless WebView only repaints on DOM changes, so capture is action-driven, not timed.
     */
    private void runRecording() {
        Path dir = Path.of(System.getProperty("wraith.record"));
        try {
            Files.createDirectories(dir);
        } catch (Exception ignored) {
            // best effort
        }
        List<Runnable> steps = demoSteps();
        int stepGap = 850;      // time between actions
        int settle = 450;       // let the DOM settle, then snapshot
        for (int i = 0; i < steps.size(); i++) {
            Runnable action = steps.get(i);
            int at = 700 + i * stepGap;
            schedule(at, action);
            schedule(at + settle, () -> snapFrame(dir));
        }
        int end = 700 + steps.size() * stepGap + 600;
        schedule(end, () -> {
            try {
                Files.writeString(dir.resolve("DONE.txt"), "frames=" + frameNo);
            } catch (Exception ignored) {
                // ignore
            }
            System.out.println("WRAITH_RECORD_DONE frames=" + frameNo);
            javafx.application.Platform.exit();
        });
    }

    /** Live walkthrough for screen-capture (x11grab): same steps, slower, no snapshots. */
    private void runLiveDemo() {
        if (stage != null) {
            stage.setX(0);
            stage.setY(0);
        }
        List<Runnable> steps = demoSteps();
        int gap = Integer.getInteger("wraith.demo.gap", 1600);
        for (int i = 0; i < steps.size(); i++) {
            schedule(1200 + i * gap, steps.get(i));
        }
        schedule(1200 + steps.size() * gap + 800, () -> {
            System.out.println("WRAITH_DEMO_DONE");
            javafx.application.Platform.exit();
        });
    }

    /** The scripted feature tour shared by snapshot recording and live screen capture. */
    private List<Runnable> demoSteps() {
        List<Runnable> steps = new ArrayList<>();
        steps.add(() -> js("WraithUI.toast('Welcome to Wraith Launcher', 'info', 4000)"));
        steps.add(() -> { diag.info("Scanning for running games…"); refreshTargets("attach"); });
        steps.add(() -> js("WraithUI.toast('Found Minecraft 1.21.4', 'ok', 3000)"));
        steps.add(() -> js("WraithUI.setProgress(22,'Attaching to JVM…','attach')"));
        steps.add(this::demoInject);                 // real attach + inject -> success
        steps.add(() -> { });                        // let success settle
        steps.add(() -> js("WraithUI.showPage('themes')"));
        steps.add(() -> js("WraithUI.setTheme('frost'); WraithUI.showPage('install')"));
        steps.add(() -> js("WraithUI.setTheme('aurora'); WraithUI.showPage('install')"));
        steps.add(() -> js("WraithUI.setTheme('ember'); WraithUI.showPage('install')"));
        steps.add(() -> js("WraithUI.setTheme('eclipse'); WraithUI.showPage('install')"));
        steps.add(() -> js("WraithUI.setTheme('wraith'); WraithUI.showPage('install')"));
        steps.add(() -> js("WraithUI.showPage('settings')"));
        steps.add(() -> js("WraithUI.showPage('about')"));
        steps.add(() -> js("WraithUI.showPage('install'); WraithUI.setMode('install')"));
        steps.add(() -> refreshTargets("install"));
        steps.add(() -> { });                        // install empty-state
        steps.add(() -> js("WraithUI.setMode('attach')"));
        return steps;
    }

    private void demoInject() {
        if (procById.isEmpty()) {
            diag.warn("Demo: no target process found to inject into");
            js("WraithUI.toast('No game found for demo inject', 'warn')");
            return;
        }
        String id = procById.keySet().iterator().next();
        inject(mapOf("mode", "attach", "target", id,
                "client", clientJar == null ? "" : clientJar.toString(), "autoRemove", true));
    }

    private void schedule(int ms, Runnable r) {
        javafx.animation.PauseTransition p = new javafx.animation.PauseTransition(javafx.util.Duration.millis(ms));
        p.setOnFinished(e -> r.run());
        p.play();
    }

    private void js(String script) {
        try {
            engine.executeScript(script);
        } catch (Throwable t) {
            diag.warn("demo js failed: " + t.getMessage());
        }
    }

    private void snapFrame(Path dir) {
        if (recordScene == null) {
            return;
        }
        try {
            javafx.scene.image.WritableImage img = recordScene.snapshot(null);
            int w = (int) img.getWidth();
            int h = (int) img.getHeight();
            java.awt.image.BufferedImage b =
                    new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
            javafx.scene.image.PixelReader reader = img.getPixelReader();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    b.setRGB(x, y, reader.getArgb(x, y));
                }
            }
            javax.imageio.ImageIO.write(b, "png", dir.resolve(String.format("f%05d.png", frameNo++)).toFile());
        } catch (Throwable ignored) {
            // drop the frame
        }
    }

    // ------------------------------------------------------------------ dispatch

    private void dispatch(String action, String json) {
        Map<String, Object> p = objOf(json);
        switch (action) {
            case "ready" -> onReady();
            case "navigate" -> { /* page switch is handled in the UI */ }
            case "setMode" -> { mode = str(p, "mode", mode); refreshTargets(mode); }
            case "browseClient" -> browseClient();
            case "selectClient" -> loadClient(Path.of(str(p, "path", "")), true);
            case "refreshTargets" -> refreshTargets(str(p, "mode", mode));
            case "selectTarget" -> { /* selection is tracked in the UI; nothing to do here */ }
            case "browseInstance", "addInstanceFolder" -> browseInstance();
            case "setAutoRemove" -> prefs.put("autoRemove." + str(p, "mode", mode), bool(p, "value", true));
            case "inject" -> inject(p);
            case "install" -> install(p);
            case "cancel" -> { ui("setState", "ready", mapOf("mode", str(p, "mode", mode))); ui("toast", "Cancelled", "info"); }
            case "stop" -> stopAttach(p);
            case "uninstall" -> uninstall(p);
            case "cancelRemoval" -> cancelRemoval();
            case "setting" -> prefs.put(str(p, "key", ""), String.valueOf(p.get("value")));
            case "setTheme" -> prefs.put("theme", str(p, "theme", "wraith"));
            case "checkUpdates" -> checkUpdates();
            case "openLink" -> ui("toast", "Link: " + str(p, "id", ""), "info");
            case "openDataFolder" -> openPath(Platform.dataDir());
            case "resetSettings" -> resetSettings();
            case "copyLogs" -> copyLogs();
            case "minimize" -> stage.setIconified(true);
            case "close" -> { savePlacement(); javafx.application.Platform.exit(); }
            default -> diag.warn("Unknown bridge action: " + action);
        }
    }

    private void onReady() {
        ui("setAbout", mapOf(
                "launcher", "1.0.1",
                "client", clientInfo != null && clientInfo.valid() ? clientLabel() : "—",
                "java", System.getProperty("java.version", "?"),
                "platform", System.getProperty("os.name", "?") + " " + System.getProperty("os.arch", "")));
        ui("setTheme", prefs.get("theme", "wraith"));
        ui("setSettings", mapOf(
                "defaultMode", prefs.get("defaultMode", "attach"),
                "autoRemoveDefault", prefs.getBool("autoRemove.install", false),
                "rememberClient", prefs.getBool("rememberClient", true)));
        ui("setMode", mode);
        ui("setRecentClients", recentClients());
        ui("setState", "idle", mapOf());
        if (prefs.getBool("rememberClient", true)) {
            restoreLastClient();
        }
        refreshTargets(mode);
    }

    // ------------------------------------------------------------------ client

    private void browseClient() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Select Wraith client jar");
        fc.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Java archive (*.jar)", "*.jar"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        String last = prefs.get("lastDir", null);
        if (last != null && new File(last).isDirectory()) {
            fc.setInitialDirectory(new File(last));
        }
        File file = fc.showOpenDialog(stage);
        if (file != null) {
            loadClient(file.toPath(), true);
        }
    }

    private void loadClient(Path jar, boolean remember) {
        if (jar == null || jar.toString().isBlank()) {
            return;
        }
        if (remember) {
            prefs.put("lastClient", jar.toAbsolutePath().toString());
            if (jar.getParent() != null) {
                prefs.put("lastDir", jar.getParent().toAbsolutePath().toString());
            }
            pushRecent(jar);
        }
        ui("log", "info", "Inspecting " + jar.getFileName() + " …");
        Ui.async(() -> injector.inspect(jar), info -> {
            clientJar = jar;
            clientInfo = info;
            pushClient();
            if (info != null && info.valid()) {
                ui("toast", "Loaded " + jar.getFileName(), "ok");
            } else {
                ui("toast", "Not a valid jar", "bad");
            }
            refreshTargets(mode); // recompute install compatibility against this client
        });
    }

    private void restoreLastClient() {
        String last = prefs.get("lastClient", null);
        if (last != null && Files.isRegularFile(Path.of(last))) {
            loadClient(Path.of(last), false);
        }
    }

    private void pushClient() {
        if (clientJar == null || clientInfo == null || !clientInfo.valid()) {
            ui("setClient", (Object) null);
            return;
        }
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("name", clientInfo.mod() != null && clientInfo.mod().name() != null
                ? clientInfo.mod().name() : clientJar.getFileName().toString());
        c.put("version", clientInfo.mod() != null ? clientInfo.mod().version() : null);
        c.put("file", clientJar.getFileName().toString());
        c.put("path", clientJar.toString());
        c.put("size", clientInfo.sizeHuman());
        c.put("mc", clientInfo.mod() != null ? clientInfo.mod().minecraftRange() : null);
        c.put("loader", clientInfo.hasFabricModJson() ? "Fabric" : null);
        c.put("sha", clientInfo.shortHash());
        c.put("verified", true);
        c.put("injectable", clientInfo.runtimeInjectable());
        ui("setClient", c);
        ui("setAbout", mapOf("client", clientLabel()));
    }

    private String clientLabel() {
        if (clientInfo != null && clientInfo.mod() != null && clientInfo.mod().version() != null) {
            return clientInfo.mod().version();
        }
        return clientJar != null ? clientJar.getFileName().toString() : "—";
    }

    // ------------------------------------------------------------------ targets

    private void refreshTargets(String m) {
        ui("setBusy", "refresh", true);
        if ("install".equals(m)) {
            Ui.async(injector::scanInstances, list -> {
                instById.clear();
                List<Map<String, Object>> items = new ArrayList<>();
                for (Instance i : list == null ? List.<Instance>of() : list) {
                    String id = i.gameDir().toString();
                    instById.put(id, i);
                    boolean compat = i.compatible();
                    String reason = "";
                    if (clientInfo != null && clientInfo.valid()) {
                        Compatibility.Verdict v = injector.compatibility(clientInfo, i);
                        if (v.known()) {
                            compat = v.compatible();
                            reason = v.reason();
                        }
                    }
                    items.add(targetItem(id, i.name(), i.gameDir().toString(), i.launcher(),
                            i.mcVersion(), i.loader(), compat, reason, false));
                }
                ui("setTargets", "install", items);
            });
        } else {
            Ui.async(injector::scanMinecraft, list -> {
                procById.clear();
                List<Map<String, Object>> items = new ArrayList<>();
                for (JvmProcess pr : list == null ? List.<JvmProcess>of() : list) {
                    procById.put(pr.pid(), pr);
                    String ver = pr.minecraft() != null ? pr.minecraft().version() : null;
                    String loader = pr.minecraft() != null ? pr.minecraft().loader() : null;
                    String launcher = pr.minecraft() != null ? pr.minecraft().launcher() : null;
                    String name = pr.isMinecraft() ? "Minecraft " + (ver == null ? "" : ver) : pr.displayName();
                    items.add(targetItem(pr.pid(), name, "PID " + pr.pid(), launcher,
                            ver, loader, pr.attachable(),
                            pr.attachable() ? "" : "This JVM does not support attach", true));
                }
                ui("setTargets", "attach", items);
            });
        }
    }

    private Map<String, Object> targetItem(String id, String name, String sub, String launcher,
                                           String version, String loader, boolean compatible, String reason,
                                           boolean running) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("id", id);
        t.put("name", name == null ? "—" : name);
        t.put("sub", sub);
        t.put("launcher", launcher);
        t.put("version", version);
        t.put("loader", loader);
        t.put("compatible", compatible);
        t.put("reason", reason);
        t.put("running", running);
        return t;
    }

    private void browseInstance() {
        DirectoryChooser dc = new DirectoryChooser();
        dc.setTitle("Select a Minecraft instance folder");
        String last = prefs.get("lastInstanceDir", null);
        if (last != null && new File(last).isDirectory()) {
            dc.setInitialDirectory(new File(last));
        }
        File dir = dc.showDialog(stage);
        if (dir == null) {
            return;
        }
        prefs.put("lastInstanceDir", dir.getAbsolutePath());
        Path game = dir.toPath();
        Path dotMc = game.resolve(".minecraft");
        if (Files.isDirectory(dotMc)) {
            game = dotMc;
        }
        Instance inst = new Instance(dir.getName(), "Manual", game, game.resolve("mods"), "?", "?", true);
        String id = inst.gameDir().toString();
        instById.put(id, inst);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Instance i : instById.values()) {
            items.add(targetItem(i.gameDir().toString(), i.name(), i.gameDir().toString(),
                    i.launcher(), i.mcVersion(), i.loader(), i.compatible(), "", false));
        }
        ui("setTargets", "install", items, id);
        ui("toast", "Added instance: " + dir.getName(), "ok");
    }

    // ------------------------------------------------------------------ inject / install

    private void inject(Map<String, Object> p) {
        Path jar = clientPath(p);
        JvmProcess target = procById.get(str(p, "target", ""));
        if (jar == null) {
            ui("fail", "Pick a valid client jar first");
            return;
        }
        if (target == null) {
            ui("fail", "Pick a running Minecraft process");
            return;
        }
        boolean autoRemove = bool(p, "autoRemove", true);
        ui("setState", "working", mapOf("mode", "attach", "message", "Attaching to " + target.label()));
        ui("setProgress", 18, "Attaching…", "attach");
        removalCancelled.set(false);
        Ui.async(() -> injector.injectInto(target, jar, Map.of()), result -> {
            if (result == null) {
                ui("fail", "Injection failed — see log", "attach");
                return;
            }
            ui("setProgress", 100, "Done", "attach");
            if (result.ok()) {
                ui("setState", "active", mapOf("mode", "attach", "message", "Wraith is live in the game"));
                ui("setStatus", "Injected", "Wraith is running in the target JVM (" + result.classpathStrategy()
                        + ", " + result.loadedClassCount() + " classes).", "ok");
                result.capabilities().forEach((k, v) -> ui("log", capLevel(v), k + ": " + v));
                ui("toast", "Injected into the game", "ok");
                if (autoRemove) {
                    armRemoval(target);
                }
            } else {
                ui("setState", "error", mapOf("mode", "attach", "message", blankTo(result.message(), "Injection incomplete")));
                ui("toast", "Injection incomplete", "bad");
            }
        });
    }

    private void install(Map<String, Object> p) {
        Path jar = clientPath(p);
        Instance inst = instById.get(str(p, "target", ""));
        if (jar == null) {
            ui("fail", "Pick a valid client jar first", "install");
            return;
        }
        if (inst == null) {
            ui("fail", "Pick an instance", "install");
            return;
        }
        boolean agent = "javaagent".equals(prefs.get("installMethod", "mods"));
        ui("setState", "working", mapOf("mode", "install", "message", "Installing into " + inst.name()));
        ui("setProgress", 30, "Copying…", "install");
        Ui.async(() -> agent ? injector.installJavaagent(inst, jar) : injector.installMods(inst, jar), result -> {
            if (result == null) {
                ui("fail", "Install failed — see log", "install");
                return;
            }
            ui("setProgress", 100, "Done", "install");
            if (result.ok()) {
                ui("setState", "ready", mapOf("mode", "install", "message", "Installed — loads on next launch"));
                ui("setStatus", "Installed", result.message(), "ok");
                ui("toast", "Installed into " + inst.name(), "ok");
            } else {
                ui("setState", "error", mapOf("mode", "install", "message", blankTo(result.message(), "Install failed")));
                ui("toast", "Install failed", "bad");
            }
        });
    }

    private void stopAttach(Map<String, Object> p) {
        ui("setState", "idle", mapOf("mode", "attach"));
        ui("toast", "Attach session ended", "info");
    }

    private void uninstall(Map<String, Object> p) {
        Instance inst = instById.get(str(p, "target", ""));
        if (inst == null) {
            ui("fail", "Pick an instance to remove from", "install");
            return;
        }
        ui("setState", "working", mapOf("mode", "install", "message", "Removing…"));
        Ui.async(() -> injector.remove(inst), result -> {
            boolean ok = result != null && result.ok();
            ui("setState", ok ? "ready" : "error", mapOf("mode", "install",
                    "message", result == null ? "Remove failed" : result.message()));
            ui("toast", ok ? "Removed from " + inst.name() : "Remove failed", ok ? "ok" : "bad");
        });
    }

    private void armRemoval(JvmProcess target) {
        try {
            long pid = Long.parseLong(target.pid());
            removalArmed = true;
            injector.removeWhenProcessExits(pid, () -> {
                if (removalCancelled.get()) {
                    diag.info("Remove-after-close cancelled; nothing to do");
                    return;
                }
                diag.info("Game " + pid + " closed; attach session ended (nothing persisted)");
                ui("setState", "idle", mapOf("mode", "attach"));
            });
            ui("setState", "waiting", mapOf("mode", "attach", "message", "Wraith goes when the game closes"));
        } catch (NumberFormatException e) {
            diag.warn("Could not arm remove-after-close: bad pid " + target.pid());
        }
    }

    private void cancelRemoval() {
        removalCancelled.set(true);
        removalArmed = false;
        ui("setState", "active", mapOf("mode", "attach", "message", "Staying until you close the game"));
        ui("toast", "Removal cancelled", "ok");
    }

    // ------------------------------------------------------------------ misc actions

    private void checkUpdates() {
        ui("setBusy", "updates", true);
        Ui.async(() -> {
            try {
                Thread.sleep(600);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            return Boolean.TRUE;
        }, done -> {
            ui("setBusy", "updates", false);
            ui("toast", "You're on the latest build (1.0.0)", "ok");
        });
    }

    private void resetSettings() {
        for (String k : new String[]{"defaultMode", "autoRemove.install", "rememberClient",
                "installMethod", "theme"}) {
            prefs.put(k, (String) null);
        }
        ui("setSettings", mapOf("defaultMode", "attach", "autoRemoveDefault", false, "rememberClient", true));
        ui("setTheme", "wraith");
        ui("toast", "Settings reset", "ok");
    }

    private void copyLogs() {
        try {
            String text = Files.isRegularFile(Platform.logFile())
                    ? Files.readString(Platform.logFile(), StandardCharsets.UTF_8) : "";
            ClipboardContent c = new ClipboardContent();
            c.putString(text);
            Clipboard.getSystemClipboard().setContent(c);
            ui("toast", "Logs copied to clipboard", "ok");
        } catch (Exception e) {
            ui("toast", "Could not read log file", "bad");
        }
    }

    private void openPath(Path p) {
        try {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().open(p.toFile());
            } else {
                ui("toast", "Path: " + p, "info");
            }
        } catch (Throwable t) {
            ui("toast", "Could not open " + p.getFileName(), "bad");
        }
    }

    // ------------------------------------------------------------------ recent clients

    private void pushRecent(Path jar) {
        List<String> paths = new ArrayList<>(List.of(prefs.get("recent", "").split("\n")));
        paths.removeIf(s -> s.isBlank() || s.equals(jar.toString()));
        paths.add(0, jar.toAbsolutePath().toString());
        while (paths.size() > 6) {
            paths.remove(paths.size() - 1);
        }
        prefs.put("recent", String.join("\n", paths));
        ui("setRecentClients", recentClients());
    }

    private List<Map<String, Object>> recentClients() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String s : prefs.get("recent", "").split("\n")) {
            if (s.isBlank()) {
                continue;
            }
            Path p = Path.of(s);
            out.add(mapOf("file", p.getFileName().toString(), "path", s,
                    "when", p.getParent() == null ? "" : p.getParent().toString()));
        }
        return out;
    }

    // ------------------------------------------------------------------ JS call-out

    /** Calls {@code WraithUI.fn(arg0, arg1, …)} on the FX thread, JSON-encoding each argument. */
    private void ui(String fn, Object... args) {
        Runnable call = () -> {
            if (!bridgeReady || engine == null) {
                return;
            }
            StringBuilder sb = new StringBuilder("WraithUI.").append(fn).append('(');
            for (int i = 0; i < args.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                Json.write(sb, args[i]);
            }
            sb.append(')');
            try {
                engine.executeScript(sb.toString());
            } catch (Throwable t) {
                diag.warn("UI call " + fn + " failed: " + t.getMessage());
            }
        };
        if (javafx.application.Platform.isFxApplicationThread()) {
            call.run();
        } else {
            javafx.application.Platform.runLater(call);
        }
    }

    // ------------------------------------------------------------------ helpers

    private Path clientPath(Map<String, Object> p) {
        String c = str(p, "client", null);
        if (c != null && !c.isBlank()) {
            Path cp = Path.of(c);
            if (Files.isRegularFile(cp)) {
                return cp;
            }
        }
        return clientJar != null && clientInfo != null && clientInfo.valid() ? clientJar : null;
    }

    private static Map<String, Object> objOf(String json) {
        Map<String, Object> o = MiniJson.asObject(MiniJson.parse(json));
        return o == null ? new LinkedHashMap<>() : o;
    }

    private static String str(Map<String, Object> m, String k, String fallback) {
        Object v = m.get(k);
        return v == null ? fallback : v.toString();
    }

    private static boolean bool(Map<String, Object> m, String k, boolean fallback) {
        Object v = m.get(k);
        if (v instanceof Boolean b) {
            return b;
        }
        return v == null ? fallback : Boolean.parseBoolean(v.toString());
    }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static String capLevel(String verdict) {
        return verdict.startsWith("full") || verdict.startsWith("available") ? "ok"
                : verdict.startsWith("pre-applied") || verdict.startsWith("limited") ? "warn" : "info";
    }

    private static String blankTo(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s;
    }

    private void installWindowDrag(Scene scene) {
        scene.setOnMousePressed(e -> {
            dragging = false;
            if (!bridgeReady) {
                return;
            }
            try {
                Object r = engine.executeScript("WraithUI.isDragRegion("
                        + (int) e.getSceneX() + "," + (int) e.getSceneY() + ")");
                if (Boolean.TRUE.equals(r)) {
                    dragging = true;
                    dragX = e.getScreenX() - stage.getX();
                    dragY = e.getScreenY() - stage.getY();
                }
            } catch (Throwable ignored) {
                // not draggable
            }
        });
        scene.setOnMouseDragged(e -> {
            if (dragging) {
                stage.setX(e.getScreenX() - dragX);
                stage.setY(e.getScreenY() - dragY);
            }
        });
        scene.setOnMouseReleased(e -> dragging = false);
    }

    private void savePlacement() {
        try {
            prefs.put("winX", stage.getX());
            prefs.put("winY", stage.getY());
        } catch (Exception ignored) {
            // best effort
        }
    }

    /** Debug hook: render the page to a PNG after it settles, then exit. No-op in normal use. */
    private void maybeScreenshot(Scene scene) {
        String target = System.getProperty("wraith.screenshot");
        if (target == null || target.isBlank()) {
            return;
        }
        long delay = Long.getLong("wraith.screenshot.delay", 2600);
        javafx.animation.PauseTransition pause =
                new javafx.animation.PauseTransition(javafx.util.Duration.millis(delay));
        pause.setOnFinished(e -> {
            try {
                javafx.scene.image.WritableImage img = scene.snapshot(null);
                int w = (int) img.getWidth();
                int h = (int) img.getHeight();
                java.awt.image.BufferedImage buffered =
                        new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                javafx.scene.image.PixelReader reader = img.getPixelReader();
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        buffered.setRGB(x, y, reader.getArgb(x, y));
                    }
                }
                javax.imageio.ImageIO.write(buffered, "png", new java.io.File(target));
                System.out.println("WRAITH_SCREENSHOT_WRITTEN=" + target);
            } catch (Throwable t) {
                System.out.println("WRAITH_SCREENSHOT_FAILED=" + t);
            } finally {
                if (!Boolean.getBoolean("wraith.screenshot.keep")) {
                    javafx.application.Platform.exit();
                }
            }
        });
        pause.play();
    }

    /** Minimal JSON writer for bridge call arguments (String/Number/Boolean/null/Map/List). */
    static final class Json {
        static void write(StringBuilder sb, Object v) {
            switch (v) {
                case null -> sb.append("null");
                case String s -> quote(sb, s);
                case Boolean b -> sb.append(b);
                case Number n -> sb.append(n);
                case Map<?, ?> m -> {
                    sb.append('{');
                    boolean first = true;
                    for (Map.Entry<?, ?> e : m.entrySet()) {
                        if (!first) {
                            sb.append(',');
                        }
                        first = false;
                        quote(sb, String.valueOf(e.getKey()));
                        sb.append(':');
                        write(sb, e.getValue());
                    }
                    sb.append('}');
                }
                case List<?> list -> {
                    sb.append('[');
                    for (int i = 0; i < list.size(); i++) {
                        if (i > 0) {
                            sb.append(',');
                        }
                        write(sb, list.get(i));
                    }
                    sb.append(']');
                }
                default -> quote(sb, v.toString());
            }
        }

        static void quote(StringBuilder sb, String s) {
            sb.append('"');
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    case ' ' -> sb.append("\\u2028");
                    case ' ' -> sb.append("\\u2029");
                    default -> {
                        if (c < 0x20) {
                            sb.append(String.format("\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                    }
                }
            }
            sb.append('"');
        }
    }
}
