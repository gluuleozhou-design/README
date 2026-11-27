package dev.wraith.injector.cli;

import dev.wraith.injector.core.Compatibility;
import dev.wraith.injector.core.Diagnostics;
import dev.wraith.injector.core.Injector;
import dev.wraith.injector.core.Platform;
import dev.wraith.injector.model.InjectResult;
import dev.wraith.injector.model.InstallResult;
import dev.wraith.injector.model.Instance;
import dev.wraith.injector.model.JarInfo;
import dev.wraith.injector.model.JvmProcess;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Command-line front-end to the injector engine.
 *
 * <p>The CLI is the headless twin of the GUI: everything the launcher can do is reachable here,
 * which keeps the engine honest and scriptable, and makes the whole foundation testable without a
 * display.</p>
 *
 * <pre>
 *   wraith-injector scan
 *   wraith-injector instances
 *   wraith-injector inspect &lt;client.jar&gt;
 *   wraith-injector inject   --pid &lt;pid&gt; --client &lt;jar&gt; [--remove-after-close]
 *   wraith-injector install  --instance &lt;name&gt; --client &lt;jar&gt; [--mode mods|javaagent] [--remove-after-close]
 *   wraith-injector remove   --instance &lt;name&gt;
 *   wraith-injector agent
 * </pre>
 */
public final class WraithInjectorCli {

    public static void main(String[] args) {
        Diagnostics diag = new Diagnostics(Platform.logFile());
        diag.onLine(line -> {
            if (!line.level().equals("INFO")) {
                System.err.println(line);
            }
        });

        if (args.length == 0) {
            usage();
            return;
        }
        String cmd = args[0].toLowerCase(Locale.ROOT);
        Map<String, String> opts = parseOptions(args);
        Injector injector = new Injector(diag);

        try {
            switch (cmd) {
                case "scan" -> cmdScan(injector);
                case "instances" -> cmdInstances(injector);
                case "inspect" -> cmdInspect(injector, positional(args));
                case "inject" -> cmdInject(injector, opts);
                case "install" -> cmdInstall(injector, opts);
                case "remove" -> cmdRemove(injector, opts);
                case "agent" -> System.out.println("Agent jar: "
                        + (injector.agentJar() == null ? "NOT FOUND" : injector.agentJar()));
                case "help", "-h", "--help" -> usage();
                default -> {
                    System.err.println("Unknown command: " + cmd);
                    usage();
                }
            }
        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(2);
        }
    }

    private static void cmdScan(Injector injector) {
        List<JvmProcess> procs = injector.scanProcesses();
        if (procs.isEmpty()) {
            System.out.println("No attachable JVMs found.");
            return;
        }
        System.out.println("Discovered JVMs (Minecraft first):");
        for (JvmProcess p : procs) {
            String tag = p.isMinecraft() ? "[MC]" : "[  ]";
            System.out.printf("  %s pid %-8s %s%n", tag, p.pid(), p.isMinecraft()
                    ? "Minecraft " + p.minecraft().version() + " / " + p.minecraft().loader()
                      + " / " + p.minecraft().launcher()
                    : trim(p.displayName()));
        }
    }

    private static void cmdInstances(Injector injector) {
        List<Instance> instances = injector.scanInstances();
        if (instances.isEmpty()) {
            System.out.println("No launcher instances found.");
            return;
        }
        System.out.println("Installable instances:");
        for (Instance i : instances) {
            System.out.printf("  %-28s %-8s %-9s %s%n", i.name(), i.mcVersion(), i.loader(), i.gameDir());
        }
    }

    private static void cmdInspect(Injector injector, String jarPath) {
        if (jarPath == null) {
            System.err.println("usage: inspect <client.jar>");
            return;
        }
        JarInfo info = injector.inspect(Path.of(jarPath));
        System.out.println("File:        " + info.path());
        System.out.println("Valid jar:   " + info.valid() + (info.error() != null ? " (" + info.error() + ")" : ""));
        System.out.println("Size:        " + info.sizeHuman());
        System.out.println("SHA-256:     " + info.sha256());
        System.out.println("fabric.mod:  " + info.hasFabricModJson());
        if (info.mod() != null) {
            System.out.println("Mod:         " + info.mod().name() + " (" + info.mod().id() + ") "
                    + info.mod().version());
            System.out.println("MC range:    " + info.mod().minecraftRange());
            System.out.println("Entrypoints: " + info.mod().clientEntrypoints());
        }
        System.out.println("Agent jar:   " + info.isAgentJar());
        System.out.println("Runtime-injectable (publishes InjectedEntry): " + info.runtimeInjectable());
    }

    private static void cmdInject(Injector injector, Map<String, String> opts) {
        String pid = require(opts, "pid");
        Path client = opts.containsKey("client") ? Path.of(opts.get("client")) : null;
        JvmProcess target = injector.scanProcesses().stream()
                .filter(p -> p.pid().equals(pid)).findFirst()
                .orElse(new JvmProcess(pid, "pid " + pid, "pid " + pid, null, true));

        InjectResult r = injector.injectInto(target, client, new HashMap<>());
        System.out.println("Injected:    " + r.ok());
        System.out.println("Phase:       " + r.phase());
        System.out.println("Fabric:      " + r.fabricPresent() + " (mixins=" + r.fabricMixins() + ")");
        System.out.println("Loader:      " + r.targetClassLoader());
        System.out.println("Strategy:    " + r.classpathStrategy());
        System.out.println("Classes:     " + r.loadedClassCount() + " already loaded");
        System.out.println("Client:      " + r.clientStatus());
        System.out.println("Message:     " + r.message());
        if (!r.capabilities().isEmpty()) {
            System.out.println("Capabilities:");
            r.capabilities().forEach((k, v) -> System.out.println("  - " + k + ": " + v));
        }
        if (flag(opts, "remove-after-close") && r.ok()) {
            injector.removeWhenProcessExits(Long.parseLong(pid),
                    () -> System.out.println("[remove-after-close] game " + pid + " closed; nothing persisted (attach mode)"));
            System.out.println("Remove-after-close armed for pid " + pid);
        }
    }

    private static void cmdInstall(Injector injector, Map<String, String> opts) {
        String instanceSel = require(opts, "instance");
        Path client = Path.of(require(opts, "client"));
        String mode = opts.getOrDefault("mode", "mods");

        Instance instance = findInstance(injector, instanceSel);
        if (instance == null) {
            System.err.println("No instance matching '" + instanceSel + "'. Try: instances");
            return;
        }
        JarInfo jar = injector.inspect(client);
        Compatibility.Verdict v = injector.compatibility(jar, instance);
        System.out.println("Compatibility: " + (v.known() ? v.compatible() : "unknown") + " — " + v.reason());

        InstallResult r = mode.equals("javaagent")
                ? injector.installJavaagent(instance, client)
                : injector.installMods(instance, client);
        System.out.println("Install ok:  " + r.ok());
        System.out.println("Mode:        " + r.mode());
        System.out.println("Path:        " + r.installedPath());
        System.out.println("Message:     " + r.message());

        if (flag(opts, "remove-after-close")) {
            System.out.println("Note: install mode persists on disk. To auto-remove, inject live with "
                    + "--remove-after-close, or run: remove --instance " + instance.name());
        }
    }

    private static void cmdRemove(Injector injector, Map<String, String> opts) {
        Instance instance = findInstance(injector, require(opts, "instance"));
        if (instance == null) {
            System.err.println("No matching instance.");
            return;
        }
        InstallResult r = injector.remove(instance);
        System.out.println(r.message());
    }

    private static Instance findInstance(Injector injector, String sel) {
        for (Instance i : injector.scanInstances()) {
            if (i.name().equalsIgnoreCase(sel) || i.gameDir().toString().equals(sel)
                    || i.gameDir().getParent() != null && i.gameDir().getParent().toString().equals(sel)) {
                return i;
            }
        }
        return null;
    }

    // ---- tiny arg parsing ----

    private static Map<String, String> parseOptions(String[] args) {
        Map<String, String> opts = new HashMap<>();
        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            if (a.startsWith("--")) {
                String key = a.substring(2);
                if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                    opts.put(key, args[++i]);
                } else {
                    opts.put(key, "true");
                }
            }
        }
        return opts;
    }

    private static String positional(String[] args) {
        return args.length >= 2 && !args[1].startsWith("--") ? args[1] : null;
    }

    private static String require(Map<String, String> opts, String key) {
        String v = opts.get(key);
        if (v == null || v.isBlank() || v.equals("true")) {
            throw new IllegalArgumentException("missing required --" + key);
        }
        return v;
    }

    private static boolean flag(Map<String, String> opts, String key) {
        return "true".equals(opts.get(key)) || opts.containsKey(key);
    }

    private static String trim(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 70 ? s.substring(0, 67) + "..." : s;
    }

    private static void usage() {
        System.out.println("""
            Wraith Injector — runtime JVM injection for the Wraith client

            Usage:
              scan                                      list attachable JVMs (Minecraft first)
              instances                                 list launcher instances to install into
              inspect <client.jar>                      validate a jar and show its metadata
              inject  --pid <pid> --client <jar> [--remove-after-close]
                                                        attach to a running game and inject live
              install --instance <name> --client <jar> [--mode mods|javaagent] [--remove-after-close]
                                                        install into an instance (loads next launch)
              remove  --instance <name>                 remove a previous install
              agent                                     show the located wraith-agent.jar

            The agent jar is found automatically (or set -Dwraith.agent.jar=/path/to/wraith-agent.jar).
            """);
    }

    private WraithInjectorCli() {
    }
}
