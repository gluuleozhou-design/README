package harness;

import dev.wraith.WraithClient;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.List;

/**
 * Records a scripted session with Wraith's real GUI code as a video, on a virtual clock (each frame
 * is exactly 1/fps seconds later, however long it takes to rasterize). UI sounds are logged with
 * their times for the soundtrack.
 * <pre>
 *   java harness.Video script=s.txt out=clip.mp4 sounds=clip.snd theme=Void model=Nexus scale=3 bg=backdrop.png
 * </pre>
 * Script (one per line, '#' comments; coordinates in GUI pixels, i.e. screen size / scale):
 *   wait S | move X Y S | click [B] | press [B] | release [B] | drag X Y S | scroll N | key CODE | chars TEXT
 *   theme NAME | model NAME | screen clickgui|model|hud | cursor on|off | set FIELD VALUE
 */
public final class Video {
    static int fps = 30;
    static double mx = -500, my = -500;
    static boolean cursor = true, pressed;
    static net.minecraft.client.gui.screen.Screen screen;
    static java.awt.image.BufferedImage bg;
    static OutputStream ff;
    static int[] px;
    static byte[] bytes;
    static long frames;

    public static void main(String[] argv) throws Exception {
        for (String a : argv) { int i = a.indexOf('='); Main.args.put(a.substring(0, i), a.substring(i + 1)); }
        Clock.virtual = true;
        Clock.vnanos = 5_000_000_000L;
        fps = Integer.parseInt(Main.arg("fps", "30"));
        String[] size = Main.arg("size", "1920x1080").split("x");
        H.size(Integer.parseInt(size[0]), Integer.parseInt(size[1]), Double.parseDouble(Main.arg("scale", "3")));
        net.minecraft.client.MinecraftClient.textRenderer = new net.minecraft.client.font.TextRenderer();
        Main.fillStatics();
        WraithClient w = new WraithClient();
        Main.set(WraithClient.class, null, "instance", w);
        var settings = new dev.wraith.config.ClientSettings();
        Main.set(WraithClient.class, w, "settings", settings);
        var themes = new dev.wraith.theme.ThemeManager();
        themes.bind(settings);
        Main.set(WraithClient.class, w, "themes", themes);
        var hud = new dev.wraith.hud.HudManager();
        Main.set(WraithClient.class, w, "hud", hud);
        Main.set(WraithClient.class, w, "modules", new dev.wraith.module.ModuleManager(hud));
        Main.set(WraithClient.class, w, "notifications", new dev.wraith.notification.NotificationManager());
        try { Main.set(WraithClient.class, w, "keybinds", new dev.wraith.keybind.KeybindManager(w)); } catch (Throwable t) { System.err.println("keybinds: " + t); }
        try { Main.set(WraithClient.class, w, "config", new dev.wraith.config.ConfigManager(w)); } catch (Throwable t) {
            Main.set(WraithClient.class, w, "config", Main.unsafe().allocateInstance(dev.wraith.config.ConfigManager.class));
        }
        Setup.apply(w, Main.args);
        themes.setTheme(themes.find(Main.arg("theme", "Void")), false);
        themes.update();
        if (Main.args.containsKey("sounds")) Clock.soundLog = new java.io.PrintStream(new File(Main.args.get("sounds")));
        bg = Main.args.containsKey("bg") ? javax.imageio.ImageIO.read(new File(Main.args.get("bg"))) : null;
        if (bg != null) Setup.fakeWorld();
        if (Main.args.containsKey("pre")) for (String kv : Main.args.get("pre").split(";")) { // settings before the first screen
            int i = kv.indexOf(':');
            setSetting(settings, kv.substring(0, i), kv.substring(i + 1));
        }
        TitleScreen.mode = Main.arg("mode", "title");
        TitleScreen.text = Main.arg("text", "");
        TitleScreen.sub = Main.arg("sub", "");
        show(Setup.screen(Main.arg("screen", "clickgui")));

        Process p = new ProcessBuilder("ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", H.fw + "x" + H.fh,
                "-r", String.valueOf(fps), "-i", "-", "-c:v", "libx264", "-preset", "veryfast", "-crf", "15", "-pix_fmt", "yuv420p",
                Main.arg("out", "/tmp/clip.mp4")).inheritIO().redirectInput(ProcessBuilder.Redirect.PIPE).start();
        ff = new java.io.BufferedOutputStream(p.getOutputStream(), 1 << 22);
        px = new int[H.fw * H.fh];
        bytes = new byte[H.fw * H.fh * 3];

        List<String> lines = Files.readAllLines(new File(Main.arg("script", "/tmp/script.txt")).toPath());
        for (String raw : lines) {
            String line = raw.replaceAll("#.*", "").trim();
            if (line.isEmpty()) continue;
            String[] t = line.split("\\s+", 2);
            String rest = t.length > 1 ? t[1] : "";
            String[] a = rest.isEmpty() ? new String[0] : rest.split("\\s+");
            switch (t[0]) {
                case "wait" -> frames(Double.parseDouble(a[0]));
                case "move" -> move(Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2]), false);
                case "drag" -> move(Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2]), true);
                case "click" -> {
                    int b = a.length > 0 ? Integer.parseInt(a[0]) : 0;
                    screen.mouseClicked(mx, my, b);
                    screen.mouseReleased(mx, my, b);
                }
                case "press" -> { pressed = true; screen.mouseClicked(mx, my, a.length > 0 ? Integer.parseInt(a[0]) : 0); }
                case "release" -> { pressed = false; screen.mouseReleased(mx, my, a.length > 0 ? Integer.parseInt(a[0]) : 0); }
                case "scroll" -> screen.mouseScrolled(mx, my, 0, Double.parseDouble(a[0]));
                case "key" -> screen.keyPressed(Integer.parseInt(a[0]), 0, 0);
                case "chars" -> { for (char c : rest.toCharArray()) { screen.charTyped(c, 0); frames(0.06); } }
                case "theme" -> themes.setTheme(themes.find(rest), true);
                case "model" -> dev.wraith.model.Models.set(dev.wraith.model.Model.byName(rest));
                case "screen" -> show(Setup.screen(rest));
                case "cursor" -> cursor = rest.equals("on");
                case "set" -> setSetting(settings, a[0], rest.substring(a[0].length()).trim());
                default -> throw new IllegalArgumentException("unknown: " + line);
            }
        }
        ff.close();
        p.waitFor();
        if (Clock.soundLog != null) Clock.soundLog.close();
        System.out.println("frames " + frames + " (" + String.format("%.1f", frames / (double) fps) + " s)");
        System.exit(0);
    }

    static void show(net.minecraft.client.gui.screen.Screen s) {
        screen = s;
        H.screen = s;
        s.init(H.client, H.sw, H.sh);
    }

    static void setSetting(Object settings, String field, String value) throws Exception {
        java.lang.reflect.Field f = settings.getClass().getField(field);
        Object st = f.get(settings);
        if (st instanceof dev.wraith.setting.BooleanSetting b) b.set(Boolean.parseBoolean(value));
        else if (st instanceof dev.wraith.setting.ModeSetting m) m.set(value);
        else if (st instanceof dev.wraith.setting.NumberSetting n) n.set(Double.parseDouble(value));
    }

    static void frames(double seconds) throws Exception {
        long n = Math.max(1, Math.round(seconds * fps));
        for (long i = 0; i < n; i++) frame();
    }

    static void move(double x, double y, double seconds, boolean drag) throws Exception {
        double x0 = mx < -100 ? x : mx, y0 = my < -100 ? y : my;
        long n = Math.max(1, Math.round(seconds * fps));
        for (long i = 1; i <= n; i++) {
            double f = i / (double) n, e = f < 0.5 ? 4 * f * f * f : 1 - Math.pow(-2 * f + 2, 3) / 2;
            double nx = x0 + (x - x0) * e, ny = y0 + (y - y0) * e;
            if (drag) screen.mouseDragged(nx, ny, 0, nx - mx, ny - my);
            mx = nx;
            my = ny;
            frame();
        }
    }

    static void frame() throws Exception {
        Clock.vnanos += 1_000_000_000L / fps;
        if (H.screen != null && H.screen != screen) show(H.screen);
        Raster.capture = true;
        Raster.begin(H.fw, H.fh, 0xFF000000);
        if (bg != null) Raster.backdrop(bg);
        H.reset();
        screen.render(new net.minecraft.client.gui.DrawContext(), (int) Math.round(mx), (int) Math.round(my), 0f);
        if (cursor && mx > -100) drawCursor();
        Raster.img.getRGB(0, 0, H.fw, H.fh, px, 0, H.fw);
        for (int i = 0, j = 0; i < px.length; i++) {
            int c = px[i];
            bytes[j++] = (byte) (c >> 16);
            bytes[j++] = (byte) (c >> 8);
            bytes[j++] = (byte) c;
        }
        ff.write(bytes);
        frames++;
    }

    /** The pointer, as the system draws it over the game: a white arrow with a dark rim. */
    static void drawCursor() {
        Graphics2D g = Raster.img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        double s = H.fh / 1080.0 * 1.45;
        int x = (int) Math.round(mx * H.scale), y = (int) Math.round(my * H.scale);
        int[] ax = {0, 0, 4, 7, 9, 6, 11}, ay = {0, 16, 12, 18, 17, 11, 11};
        Polygon poly = new Polygon();
        for (int i = 0; i < ax.length; i++) poly.addPoint(x + (int) Math.round(ax[i] * s), y + (int) Math.round(ay[i] * s));
        g.translate(1.5, 2);
        g.setColor(new Color(0, 0, 0, 70));
        g.fill(poly);
        g.translate(-1.5, -2);
        g.setColor(Color.WHITE);
        g.fill(poly);
        g.setColor(new Color(20, 20, 24));
        g.setStroke(new BasicStroke((float) (1.1 * s), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(poly);
        g.dispose();
    }
}
