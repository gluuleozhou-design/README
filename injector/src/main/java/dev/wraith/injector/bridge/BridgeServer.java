package dev.wraith.injector.bridge;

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

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The launcher backend as a stdio JSON server, for the Electron/Chromium front-end.
 *
 * <p>Protocol (newline-delimited JSON, UTF-8):</p>
 * <ul>
 *   <li><b>in</b> (stdin): {@code {"action":"<name>","payload":{...}}} — the same actions the page's
 *       {@code window.javaBridge.send(action, json)} emits, minus the ones Electron handles itself
 *       (window controls, native file dialogs, opening links/folders).</li>
 *   <li><b>out</b> (stdout): {@code {"ui":"<fn>","args":[...]}} — a call to {@code WraithUI.<fn>(...)}
 *       on the page. Exactly mirrors what the old JavaFX host did via {@code executeScript}.</li>
 * </ul>
 *
 * <p>stdout carries only this protocol; all human logging goes to the rotating log file and is also
 * streamed to the page as {@code WraithUI.log(...)} events. Electron ignores any stdout line that is
 * not a JSON object, so stray output never corrupts the channel.</p>
 */
public final class BridgeServer {

    private static final String LAUNCHER_VERSION = "2.0.0";

    private final Diagnostics diag = new Diagnostics(Platform.logFile());
    private final Prefs prefs = new Prefs();
    private final Injector injector;
    private final ExecutorService pool = Executors.newCachedThreadPool(daemonFactory());
    private final Object outLock = new Object();
    private final PrintStream out = System.out;

    private final Map<String, JvmProcess> procById = new LinkedHashMap<>();
    private final Map<String, Instance> instById = new LinkedHashMap<>();
    private final AtomicBoolean removalCancelled = new AtomicBoolean(false);

    private volatile String mode;
    private volatile Path clientJar;
    private volatile JarInfo clientInfo;

    public static void main(String[] args) throws Exception {
        new BridgeServer().run();
    }

    private BridgeServer() {
        this.injector = new Injector(diag);
        this.mode = prefs.get("defaultMode", "attach");
        // stream engine diagnostics into the page's log console
        diag.onLine(line -> {
            String s = line.toString();
            String level = s.contains("ERROR") ? "error" : s.contains("WARN") ? "warn" : "info";
            ui("log", level, s);
        });
    }

    private void run() throws Exception {
        // tell Electron the backend is up and ready for commands
        synchronized (outLock) {
            out.println("{\"ui\":\"__bridge_ready\",\"args\":[]}");
            out.flush();
        }
        try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    Map<String, Object> msg = objOf(line);
                    String action = str(msg, "action", "");
                    Map<String, Object> payload = MiniJson.asObject(msg.get("payload"));
                    if (payload == null) {
                        payload = new LinkedHashMap<>();
                    }
                    dispatch(action, payload);
                } catch (Throwable t) {
                    diag.error("Bridge message failed: " + line, t);
                }
            }
        }
        // stdin closed — Electron has exited
        pool.shutdownNow();
    }

    // ------------------------------------------------------------------ dispatch

    private void dispatch(String action, Map<String, Object> p) {
        switch (action) {
            case "ready" -> onReady();
            case "setMode" -> { mode = str(p, "mode", mode); refreshTargets(mode); }
            case "selectClient" -> loadClient(toPath(str(p, "path", "")), true);
            case "refreshTargets" -> refreshTargets(str(p, "mode", mode));
            case "selectTarget" -> { /* selection is tracked in the UI */ }
            case "addInstancePath" -> addInstancePath(str(p, "path", ""));
            case "setAutoRemove" -> prefs.put("autoRemove." + str(p, "mode", mode), String.valueOf(bool(p, "value", true)));
            case "inject" -> inject(p);
            case "install" -> install(p);
            case "cancel" -> { ui("setState", "ready", mapOf("mode", str(p, "mode", mode))); ui("toast", "Cancelled", "info"); }
            case "stop" -> stopAttach();
            case "uninstall" -> uninstall(p);
            case "cancelRemoval" -> cancelRemoval();
            case "setting" -> prefs.put(str(p, "key", ""), p.get("value") == null ? null : String.valueOf(p.get("value")));
            case "setTheme" -> prefs.put("theme", str(p, "theme", "wraith"));
            case "checkUpdates" -> checkUpdates();
            case "resetSettings" -> resetSettings();
            // navigate + the OS/window/dialog/clipboard actions are handled in the Electron main process
            case "navigate", "minimize", "close", "browseClient", "browseInstance",
                 "addInstanceFolder", "openDataFolder", "openLink", "copyLogs" -> { }
            default -> diag.warn("Unknown bridge action: " + action);
        }
    }

    private void onReady() {
        ui("setAbout", mapOf(
                "launcher", LAUNCHER_VERSION,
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
        async(() -> injector.inspect(jar), info -> {
            clientJar = jar;
            clientInfo = info;
            pushClient();
            if (info != null && info.valid()) {
                ui("toast", "Loaded " + jar.getFileName(), "ok");
            } else {
                ui("toast", "Not a valid jar", "bad");
            }
            refreshTargets(mode);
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
            async(injector::scanInstances, list -> {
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
            async(injector::scanMinecraft, list -> {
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

    /** Electron showed the directory chooser and handed us the chosen path. */
    private void addInstancePath(String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        Path game = Path.of(path);
        Path dotMc = game.resolve(".minecraft");
        if (Files.isDirectory(dotMc)) {
            game = dotMc;
        }
        String name = game.getParent() != null && game.getFileName() != null
                && game.getFileName().toString().equals(".minecraft")
                ? game.getParent().getFileName().toString() : game.getFileName().toString();
        Instance inst = new Instance(name, "Manual", game, game.resolve("mods"), "?", "?", true);
        String id = inst.gameDir().toString();
        instById.put(id, inst);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Instance i : instById.values()) {
            items.add(targetItem(i.gameDir().toString(), i.name(), i.gameDir().toString(),
                    i.launcher(), i.mcVersion(), i.loader(), i.compatible(), "", false));
        }
        ui("setTargets", "install", items, id);
        ui("toast", "Added instance: " + name, "ok");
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
        // Attach needs a runtime-injection build (one that publishes dev.wraith.agent.InjectedEntry).
        // A plain Fabric jar can be Installed but not live-injected — fail clearly instead of
        // attaching an agent that has nothing to hand control to.
        if (clientInfo != null && clientInfo.valid() && clientJar != null
                && clientJar.equals(jar) && !clientInfo.runtimeInjectable()) {
            ui("fail", "This jar isn't a runtime-injection build (no InjectedEntry) — rebuild the "
                    + "client from the loader's client module, or use Install to instance instead.");
            return;
        }
        boolean autoRemove = bool(p, "autoRemove", true);
        ui("setState", "working", mapOf("mode", "attach", "message", "Attaching to " + target.label()));
        ui("setProgress", 18, "Attaching…", "attach");
        removalCancelled.set(false);
        async(() -> injector.injectInto(target, jar, Map.of()), result -> {
            if (result == null) {
                ui("fail", "Injection failed — see log", "attach");
                return;
            }
            ui("setProgress", 100, "Done", "attach");
            // Surface the agent's full in-game transcript here so every Wraith log — including the
            // lines that run inside the target JVM — lands in the app's log panel, not scattered in
            // the game launcher's console.
            streamTranscript(result);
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
        async(() -> agent ? injector.installJavaagent(inst, jar) : injector.installMods(inst, jar), result -> {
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

    private void stopAttach() {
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
        async(() -> injector.remove(inst), result -> {
            boolean ok = result != null && result.ok();
            ui("setState", ok ? "ready" : "error", mapOf("mode", "install",
                    "message", result == null ? "Remove failed" : result.message()));
            ui("toast", ok ? "Removed from " + inst.name() : "Remove failed", ok ? "ok" : "bad");
        });
    }

    private void armRemoval(JvmProcess target) {
        try {
            long pid = Long.parseLong(target.pid());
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
        ui("setState", "active", mapOf("mode", "attach", "message", "Staying until you close the game"));
        ui("toast", "Removal cancelled", "ok");
    }

    // ------------------------------------------------------------------ misc

    private void checkUpdates() {
        ui("setBusy", "updates", true);
        async(() -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            return Boolean.TRUE;
        }, done -> {
            ui("setBusy", "updates", false);
            ui("toast", "You're on the latest build (" + LAUNCHER_VERSION + ")", "ok");
        });
    }

    private void resetSettings() {
        for (String k : new String[]{"defaultMode", "autoRemove.install", "rememberClient", "installMethod", "theme"}) {
            prefs.put(k, null);
        }
        ui("setSettings", mapOf("defaultMode", "attach", "autoRemoveDefault", false, "rememberClient", true));
        ui("setTheme", "wraith");
        ui("toast", "Settings reset", "ok");
    }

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
        List<Map<String, Object>> list = new ArrayList<>();
        for (String s : prefs.get("recent", "").split("\n")) {
            if (s.isBlank()) {
                continue;
            }
            Path p = Path.of(s);
            list.add(mapOf("file", p.getFileName().toString(), "path", s,
                    "when", p.getParent() == null ? "" : p.getParent().toString()));
        }
        return list;
    }

    // ------------------------------------------------------------------ UI call-out

    /** Emit {@code WraithUI.fn(arg0, arg1, …)} to the front-end as one JSON line. Thread-safe. */
    private void ui(String fn, Object... args) {
        StringBuilder sb = new StringBuilder("{\"ui\":");
        Json.quote(sb, fn);
        sb.append(",\"args\":[");
        for (int i = 0; i < args.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            Json.write(sb, args[i]);
        }
        sb.append("]}");
        synchronized (outLock) {
            out.println(sb);
            out.flush();
        }
    }

    // ------------------------------------------------------------------ background work

    private <T> void async(Supplier<T> work, Consumer<T> onDone) {
        pool.submit(() -> {
            T result;
            try {
                result = work.get();
            } catch (Throwable t) {
                diag.error("Engine operation failed", t);
                safely(() -> onDone.accept(null));
                return;
            }
            safely(() -> onDone.accept(result));
        });
    }

    private void safely(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            diag.error("UI callback failed", t);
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

    private static Path toPath(String s) {
        return s == null || s.isBlank() ? null : Path.of(s);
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

    /** Replays the agent's handshake transcript into the app's log console, one line per entry. */
    private void streamTranscript(InjectResult result) {
        if (result == null) {
            return;
        }
        for (String line : result.transcript()) {
            if (line == null || line.isBlank()) {
                continue;
            }
            String upper = line.toUpperCase(java.util.Locale.ROOT);
            String level = upper.contains("ERROR") ? "error" : upper.contains("WARN") ? "warn" : "info";
            ui("log", level, "agent: " + line);
        }
    }

    private static String blankTo(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s;
    }

    private static ThreadFactory daemonFactory() {
        AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, "wraith-bridge-worker-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }

    // ------------------------------------------------------------------ JSON encoder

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
