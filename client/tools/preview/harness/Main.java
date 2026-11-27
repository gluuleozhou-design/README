package harness;

import dev.wraith.WraithClient;
import java.io.File;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

/**
 * Renders a Wraith screen offline. args: key=value
 *   out=file.png theme=Void screen=clickgui at=2.6 (seconds after opening) mouse=x,y (GUI px)
 *   size=1920x1080 scale=2 bg=file.png (a game frame behind the menu)
 */
public final class Main {
    static Map<String, String> args = new HashMap<>();

    public static void main(String[] argv) throws Exception {
        for (String a : argv) { int i = a.indexOf('='); args.put(a.substring(0, i), a.substring(i + 1)); }
        String[] size = arg("size", "1920x1080").split("x");
        H.size(Integer.parseInt(size[0]), Integer.parseInt(size[1]), Double.parseDouble(arg("scale", "2")));
        net.minecraft.client.MinecraftClient.textRenderer = new net.minecraft.client.font.TextRenderer();

        fillStatics();
        WraithClient w = new WraithClient();
        set(WraithClient.class, null, "instance", w);
        var settings = new dev.wraith.config.ClientSettings();
        set(WraithClient.class, w, "settings", settings);
        var themes = new dev.wraith.theme.ThemeManager();
        themes.bind(settings);
        set(WraithClient.class, w, "themes", themes);
        var hud = new dev.wraith.hud.HudManager();
        set(WraithClient.class, w, "hud", hud);
        set(WraithClient.class, w, "modules", new dev.wraith.module.ModuleManager(hud));
        set(WraithClient.class, w, "notifications", new dev.wraith.notification.NotificationManager());
        try { set(WraithClient.class, w, "keybinds", new dev.wraith.keybind.KeybindManager(w)); } catch (Throwable t) { System.err.println("keybinds: " + t); }
        try { set(WraithClient.class, w, "config", new dev.wraith.config.ConfigManager(w)); } catch (Throwable t) {
            System.err.println("config: " + t);
            set(WraithClient.class, w, "config", unsafe().allocateInstance(dev.wraith.config.ConfigManager.class));
        }
        Setup.apply(w, args);
        themes.setTheme(themes.find(arg("theme", "Void")), false);
        themes.update();

        net.minecraft.client.gui.screen.Screen screen = Setup.screen(arg("screen", "clickgui"));
        screen.init(H.client, H.sw, H.sh);
        java.awt.image.BufferedImage bg = args.containsKey("bg") ? javax.imageio.ImageIO.read(new File(args.get("bg"))) : null;
        if (bg != null) Setup.fakeWorld();

        String[] ms = arg("mouse", "-500,-500").split(",");
        int mx = Integer.parseInt(ms[0]), my = Integer.parseInt(ms[1]);
        double at = Double.parseDouble(arg("at", "2.6"));
        String[] shots = arg("out", "/tmp/preview.png").split(",");
        String[] times = arg("times", String.valueOf(at)).split(",");
        long t0 = System.nanoTime();
        int shot = 0;
        String[] clicks = args.containsKey("click") ? args.get("click").split(";") : new String[0];
        int nextClick = 0;
        while (shot < shots.length) {
            double now = (System.nanoTime() - t0) / 1e9;
            boolean cap = now >= Double.parseDouble(times[shot]);
            Raster.capture = cap;
            Raster.begin(H.fw, H.fh, 0xFF000000);
            if (bg != null) Raster.backdrop(bg);
            H.reset();
            Setup.beforeFrame(screen, now);
            if (nextClick < clicks.length) {           // click=x,y@seconds;x,y@seconds (GUI pixels)
                String[] c = clicks[nextClick].split("@"), xy = c[0].split(",");
                if (now >= Double.parseDouble(c[1])) {
                    int btn = c.length > 2 ? Integer.parseInt(c[2]) : 0;
                    screen.mouseClicked(Double.parseDouble(xy[0]), Double.parseDouble(xy[1]), btn);
                    screen.mouseReleased(Double.parseDouble(xy[0]), Double.parseDouble(xy[1]), btn);
                    nextClick++;
                }
            }
            screen.render(new net.minecraft.client.gui.DrawContext(), mx, my, 0f);
            if (cap) {
                javax.imageio.ImageIO.write(Raster.img, "png", new File(shots[shot]));
                System.out.println("wrote " + shots[shot] + " at " + String.format("%.2f", now) + "s");
                shot++;
            } else {
                Thread.sleep(14);
            }
        }
        System.exit(0);
    }

    /** Stub constants (Items.APPLE, Blocks.STONE...) are null; give each a distinct instance. */
    static void fillStatics() throws Exception {
        sun.misc.Unsafe u = unsafe();
        java.nio.file.Path root = java.nio.file.Path.of("/home/claude/preview/classes");
        try (var walk = java.nio.file.Files.walk(root.resolve("net/minecraft"))) {
            for (var p : (Iterable<java.nio.file.Path>) walk::iterator) {
                String f = root.relativize(p).toString();
                if (!f.endsWith(".class")) continue;
                String cn = f.substring(0, f.length() - 6).replace('/', '.');
                Class<?> c;
                try { c = Class.forName(cn, true, Main.class.getClassLoader()); } catch (Throwable t) { continue; }
                for (Field fl : c.getDeclaredFields()) {
                    int mod = fl.getModifiers();
                    if (!java.lang.reflect.Modifier.isStatic(mod) || java.lang.reflect.Modifier.isFinal(mod)) continue;
                    Class<?> t = fl.getType();
                    if (t.isPrimitive() || t.isInterface() || t.isArray() || t == String.class || !t.getName().startsWith("net.minecraft")) continue;
                    if (java.lang.reflect.Modifier.isAbstract(t.getModifiers())) continue;
                    try { fl.setAccessible(true); if (fl.get(null) == null) fl.set(null, u.allocateInstance(t)); } catch (Throwable ignored) {}
                }
            }
        }
    }

    static String arg(String k, String d) { return args.getOrDefault(k, d); }

    static void set(Class<?> c, Object o, String f, Object v) throws Exception {
        Field fl = c.getDeclaredField(f);
        fl.setAccessible(true);
        fl.set(o, v);
    }

    static sun.misc.Unsafe unsafe() throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return (sun.misc.Unsafe) f.get(null);
    }
}
