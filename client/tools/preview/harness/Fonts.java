package harness;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.geom.Rectangle2D;
import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Wraith's TTF font definitions (assets/wraith/font/*.json) through AWT, with Minecraft's sizing. */
public final class Fonts {
    public static String ASSETS = "/home/claude/wraith/src/main/resources/assets";
    public static final net.minecraft.client.font.TextHandler HANDLER = new net.minecraft.client.font.TextHandler();
    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    private static final Map<String, Face> FACES = new HashMap<>();
    private static final Map<String, Font> FILES = new HashMap<>();

    public static final class Face {
        public Font font;
        public float baseline, shiftX, capH;
    }

    public static Face face(net.minecraft.util.Identifier id) {
        String key = id == null ? "minecraft:default" : id.toString();
        return FACES.computeIfAbsent(key, k -> load(id));
    }

    private static Face load(net.minecraft.util.Identifier id) {
        String file = "wraith:poppins-medium.ttf";
        float size = 8f, sx = 0f, sy = 0f;
        if (id != null && !id.getNamespace().equals("minecraft")) {
            try {
                String json = Files.readString(new File(ASSETS + "/" + id.getNamespace() + "/font/" + id.getPath() + ".json").toPath());
                Matcher m = Pattern.compile("\"file\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
                if (m.find()) file = m.group(1);
                m = Pattern.compile("\"size\"\\s*:\\s*([0-9.]+)").matcher(json);
                if (m.find()) size = Float.parseFloat(m.group(1));
                m = Pattern.compile("\"shift\"\\s*:\\s*\\[\\s*([-0-9.]+)\\s*,\\s*([-0-9.]+)").matcher(json);
                if (m.find()) { sx = Float.parseFloat(m.group(1)); sy = Float.parseFloat(m.group(2)); }
            } catch (Exception e) {
                System.err.println("font json " + id + ": " + e);
            }
        }
        Face f = new Face();
        Font base = FILES.computeIfAbsent(file, Fonts::ttf);
        LineMetrics lm = base.deriveFont(100f).getLineMetrics("Hg", FRC);
        float pt = size * 100f / (lm.getAscent() + lm.getDescent()); // stbtt_ScaleForPixelHeight: ascent - descent = size
        f.font = base.deriveFont(pt);
        f.baseline = lm.getAscent() * pt / 100f + sy;
        f.shiftX = sx;
        Rectangle2D h = f.font.createGlyphVector(FRC, "H").getVisualBounds();
        f.capH = (float) -h.getY();
        return f;
    }

    private static Font ttf(String file) {
        String ns = file.substring(0, file.indexOf(':')), p = file.substring(file.indexOf(':') + 1);
        try {
            return Font.createFont(Font.TRUETYPE_FONT, new File(ASSETS + "/" + ns + "/font/" + p));
        } catch (Exception e) {
            throw new RuntimeException("font " + file, e);
        }
    }

    public static float width(net.minecraft.text.Text t) {
        if (t == null || t.getString().isEmpty()) return 0f;
        Face f = face(t.getStyle() == null ? null : t.getStyle().getFont());
        return (float) f.font.getStringBounds(t.getString(), FRC).getWidth();
    }

    public static net.minecraft.client.font.FontStorage storage(net.minecraft.util.Identifier id) {
        Face f = face(id);
        net.minecraft.client.font.FontStorage s = new net.minecraft.client.font.FontStorage();
        s.h$id = id;
        net.minecraft.client.font.BakedGlyph g = new net.minecraft.client.font.BakedGlyph();
        g.h$minY = f.baseline - f.capH;
        g.h$maxY = f.baseline;
        s.h$H = g;
        return s;
    }
}
