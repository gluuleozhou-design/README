package harness;

import dev.wraith.model.Model;
import dev.wraith.model.Models;
import dev.wraith.model.Tuning;
import dev.wraith.setting.NumberSetting;
import java.nio.file.*;

/** Offline checks for the model system: tuning, hard caps, persistence shared with the launcher, lotus forms. */
public final class ModelTest {
    static int pass, fail;
    static void ok(boolean c, String m) { if (c) pass++; else { fail++; System.out.println("FAIL " + m); } }
    static NumberSetting ns(String owner, String name, double v, double min, double max) {
        NumberSetting s = new NumberSetting(name, "", v, min, max, 0.01); s.setOwner(owner); return s;
    }
    public static void main(String[] a) throws Exception {
        Path game = Path.of(System.getProperty("pv.game", "/tmp/pv-game"));
        Files.createDirectories(game.resolve("wraith"));
        Files.deleteIfExists(game.resolve("wraith/model.json"));
        ok(Models.current() == Model.NEXUS, "starts as Nexus");
        NumberSetting dist = ns("Crystal Bot", "Crystal distance", 3.6, 2.8, 5.0);
        NumberSetting cps = ns("Auto Clicker", "CPS max", 19, 1, 20);
        NumberSetting react = ns("Auto Totem", "Reaction", 110, 100, 400);
        NumberSetting aim = ns("Crystal Bot", "Aim speed", 200, 60, 210);
        NumberSetting untouched = ns("Crystal Bot", "Target range", 10, 4, 16);
        ok(dist.tuned() == 3.6f && cps.tuned() == 19f, "Nexus leaves settings as they are");
        Models.set(Model.OBLIVION);
        ok(Math.abs(dist.tuned() - 3.24f) < 1e-3, "Oblivion stands closer: " + dist.tuned());
        ok(cps.tuned() == 20f, "Oblivion's clicks are capped at 20: " + cps.tuned());
        ok(aim.tuned() == 210f, "aim never past the 210 pace: " + aim.tuned());
        ok(untouched.tuned() == 10f, "settings without a tuning are untouched");
        ok(dist.get() == 3.6, "the setting itself is never changed (only how it is read)");
        Models.set(Model.SENTINEL);
        ok(react.tuned() == 100f, "Sentinel's faster re-totem still waits 100 ms: " + react.tuned());
        ok(Math.abs(dist.tuned() - 3.96f) < 1e-3, "Sentinel keeps more distance: " + dist.tuned());
        String saved = Files.readString(game.resolve("wraith/model.json"));
        ok(saved.contains("\"Sentinel\""), "picking a model saves model.json: " + saved.trim());
        // the launcher writes the same file (JSON.stringify({model}, null, 2))
        Thread.sleep(20);
        Files.writeString(game.resolve("wraith/model.json"), "{\n  \"model\": \"Revenant\"\n}\n");
        Files.setLastModifiedTime(game.resolve("wraith/model.json"), java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        Models.refresh();
        ok(Models.current() == Model.REVENANT, "a model set by the launcher is picked up: " + Models.current());
        Files.writeString(game.resolve("wraith/model.json"), "garbage");
        Files.setLastModifiedTime(game.resolve("wraith/model.json"), java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 9000));
        Models.refresh();
        ok(Models.current() == Model.REVENANT, "a broken file changes nothing");
        ok(Model.byName("oblivion") == Model.OBLIVION && Model.byName("???") == Model.NEXUS, "names are forgiving");
        for (Model m : Model.values()) {
            dev.wraith.render.Lotus.use(dev.wraith.render.Lotus.forModel(m));
            int n = dev.wraith.render.Lotus.form().layers();
            float[] ones = new float[n]; java.util.Arrays.fill(ones, 1f);
            var pieces = dev.wraith.render.Lotus.pieces(0, 0, 50, ones, ones, null, 0, 1.6f);
            ok(!pieces.isEmpty() && pieces.stream().allMatch(p -> p.length >= 6 && java.util.Arrays.stream(toD(p)).allMatch(Double::isFinite)), m.title + " lotus: " + pieces.size() + " pieces");
        }
        // the edge-lit petals stay close to the original filled colour (same numbers as the launcher's ink)
        for (int c : new int[]{0xFFA78BFA, 0xFFE0B84A, 0xFFFF5A6E, 0xFFBFE6FF}) {
            dev.wraith.render.LotusGlow.Ink in = dev.wraith.render.LotusGlow.Ink.of(c, c);
            ok(lum(in.core()) >= 0.6 * lum(c) && lum(in.rim()) >= 0.9 * lum(c),
                String.format("edge-lit #%06X only slightly darker (core #%06X, rim #%06X)", c & 0xFFFFFF, in.core() & 0xFFFFFF, in.rim() & 0xFFFFFF));
        }
        dev.wraith.render.Lotus.Form ob = dev.wraith.render.Lotus.OBLIVION;
        ok(ob != null, "Oblivion's crown form is there");
        System.out.println(pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
    static double[] toD(float[] f) { double[] d = new double[f.length]; for (int i = 0; i < f.length; i++) d[i] = f[i]; return d; }
    private static double lum(int c) { return 0.2126 * ((c >> 16) & 255) + 0.7152 * ((c >> 8) & 255) + 0.0722 * (c & 255); }
}
