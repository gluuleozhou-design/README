package harness;

import dev.wraith.font.FontManager;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.model.Model;
import dev.wraith.render.Lotus;
import dev.wraith.render.LotusGlow;
import dev.wraith.render.ModelFx;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * Title cards for the video, drawn with Wraith's own renderers and fonts:
 * title (Nexus blooms, the wordmark), models (the four in a row), card (a section title), outro.
 */
public final class TitleScreen extends dev.wraith.gui.WraithScreen {
    public static String mode = "title", text = "", sub = "";
    private float time;

    public TitleScreen() { super(net.minecraft.text.Text.literal("Title"), null); }

    @Override
    protected boolean wantsBlur() { return false; }

    private static float sm(float v) { v = Math.max(0f, Math.min(1f, v)); return v * v * (3f - 2f * v); }

    /** Text {@code s} times bigger about (cx, cy), crisp. */
    private void big(DrawContext ctx, String str, float cx, float cy, float s, float spacing, int color, FontStyle f) {
        float phys = Render2D.physicalScale();
        var ms = ctx.getMatrices();
        ms.push();
        ms.translate(cx, cy, 0f);
        ms.scale(s, s, 1f);
        Render2D.setPhysicalScale(phys * s);
        FontManager.setPhysicalScale(phys * s);
        float w = FontRenderer.widthSpaced(str, spacing, f);
        FontRenderer.drawSpaced(ctx, str, -w / 2f, 0f, spacing, color, f);
        Render2D.setPhysicalScale(phys);
        FontManager.setPhysicalScale(phys);
        ms.pop();
    }

    @Override
    protected void renderContent(DrawContext ctx, float mx, float my, float dt) {
        time += dt;
        Theme t = dev.wraith.theme.Ui.theme();
        float W = uiW, Hh = uiH, cx = W / 2f;
        boolean bare = mode.equals("stage") || mode.equals("blast"); // pure black, to be composited
        Render2D.batch(ctx, () -> {
            Render2D.rect(ctx, 0, 0, W, Hh, bare ? 0xFF000000 : 0xFF030207);
            if (!bare) Render2D.glowDot(ctx, cx, Hh * 0.45f, 0.5f, Hh * 0.9f, ColorUtil.withAlpha(t.accentDeep, 0.22f));
        });
        switch (mode) {
            case "stage" -> bloom(ctx, t, dev.wraith.model.Models.current(), cx, Hh * 0.62f, Hh * 0.26f, time * 1.0f, true);
            case "blast" -> blast(ctx, t, cx, Hh);
            case "title" -> title(ctx, t, cx, Hh);
            case "models" -> models(ctx, t, cx, Hh);
            case "outro" -> outro(ctx, t, cx, Hh);
            case "notes" -> notes(ctx, t, cx, Hh);
            default -> card(ctx, t, cx, Hh);
        }
    }

    private void bloom(DrawContext ctx, Theme t, Model m, float x, float y, float k, float lt, boolean fx) {
        var ink = LotusGlow.ink(t, m);
        if (fx) ModelFx.introBack(ctx, m, x, y, k, lt, ink);
        dev.wraith.render.vector.ShapeBuilder b = new dev.wraith.render.vector.ShapeBuilder();
        Lotus.scene(b, x, y, k, Math.min(Lotus.END, lt), dev.wraith.render.LotusRenderer.petalColor(t, m), dev.wraith.render.LotusRenderer.glowColor(t, m), Math.max(0.032f * k, 1f), false);
        Render2D.parts(ctx, b.parts(), 0f, 0f, 1f, null);
        LotusGlow.bloom(ctx, m, x, y, k, lt, ink);
        if (fx) ModelFx.introFront(ctx, m, x, y, k, lt, ink);
        if (lt > Lotus.FLASH) ModelFx.aura(ctx, m, x, y, k, time, ink, sm((lt - Lotus.FLASH) / 0.8f));
    }

    /** The menu intro on its own: bloom, collapse, explosion (same timings as the client's ClickGui). */
    private void blast(DrawContext ctx, Theme t, float cx, float H) {
        Model m = dev.wraith.model.Models.current();
        var ink = LotusGlow.ink(t, m);
        float k = Math.min(uiW, H) * 0.24f, cy = H / 2f + k * 0.55f;
        float sp = 2.5f, imp = 0.5f, det = 0.64f, since = time - det;
        if (time < imp) ModelFx.introBack(ctx, m, cx, cy, k, time * sp, ink);
        if (since >= 0f) { ModelFx.blast(ctx, m, cx, cy, k, since, uiW, H, ink); return; }
        if (time < imp) { LotusGlow.bloom(ctx, m, cx, cy, k, time * sp, ink); return; }
        float p = Math.min(1f, (time - imp) / (det - imp)), shrink = 1f - p * p;
        if (shrink > 0.02f) LotusGlow.bloom(ctx, m, cx, cy - k * 0.4f * (1f - shrink), k * shrink, imp * sp, ink);
        ModelFx.implode(ctx, m, cx, cy, k, p, ink);
    }

    private void title(DrawContext ctx, Theme t, float cx, float H) {
        float k = H * 0.24f;
        float lift = sm((time - 2.6f) / 1.0f) * H * 0.07f;
        bloom(ctx, t, Model.NEXUS, cx, H * 0.56f - lift, k, time * 1.05f, true);
        float a = sm((time - 2.7f) / 0.8f);
        if (a > 0.01f) {
            Render2D.pushAlpha(a);
            big(ctx, "Wraith", cx, H * 0.66f - lift * 0.4f + (1 - a) * 6f, 3.4f, 0f, ColorUtil.lerp(t.text, t.accent, 0.4f), FontStyle.wordmark(t));
            Render2D.popAlpha();
        }
        float b2 = sm((time - 3.4f) / 0.8f);
        if (b2 > 0.01f) {
            Render2D.pushAlpha(b2);
            big(ctx, "PVP CLIENT  ·  LAUNCHER  ·  MODELS", cx, H * 0.79f, 1.15f, 3f, ColorUtil.withAlpha(t.textSecondary, 0.9f), FontStyle.SMALL);
            Render2D.popAlpha();
        }
    }

    private void models(DrawContext ctx, Theme t, float cx, float H) {
        Model[] ms = Model.values();
        float k = H * 0.13f, gap = uiW / 4.4f;
        for (int i = 0; i < 4; i++) {
            float x = cx + (i - 1.5f) * gap, y = H * 0.55f;
            float lt = (time - 0.15f - i * 0.55f) * 1.5f;
            if (lt <= 0f) continue;
            bloom(ctx, t, ms[i], x, y, k, lt, true);
            float a = sm((lt - Lotus.FLASH) / 0.6f);
            if (a > 0.01f) {
                Render2D.pushAlpha(a);
                big(ctx, ms[i].title.toUpperCase(), x, y + k * 0.75f, 1.25f, 2.4f, ColorUtil.lerp(dev.wraith.render.LotusRenderer.petalColor(t, ms[i]), 0xFFFFFFFF, 0.3f), FontStyle.HEADER);
                big(ctx, ms[i].role.toUpperCase(), x, y + k * 0.75f + 15f, 0.95f, 2f, ColorUtil.withAlpha(t.textMuted, 0.95f), FontStyle.SMALL);
                Render2D.popAlpha();
            }
        }
        float a = sm((time - 0.1f) / 0.6f);
        Render2D.pushAlpha(a);
        big(ctx, "FOUR MODELS", cx, H * 0.14f, 1.6f, 4f, t.text, FontStyle.HEADER);
        big(ctx, "One read of the fight. Four ways to play it.", cx, H * 0.14f + 18f, 1.05f, 0f, t.textSecondary, FontStyle.BODY);
        Render2D.popAlpha();
    }

    private void card(DrawContext ctx, Theme t, float cx, float H) {
        float a = sm(time / 0.45f);
        Render2D.pushAlpha(a);
        float k = H * 0.075f;
        LotusGlow.still(ctx, dev.wraith.model.Models.current(), cx, H * 0.43f, k, LotusGlow.ink(t, dev.wraith.model.Models.current()), time, 0f);
        big(ctx, text, cx, H * 0.52f + (1 - a) * 5f, 2.2f, 5f, t.text, FontStyle.HEADER);
        if (!sub.isEmpty()) big(ctx, sub, cx, H * 0.52f + 22f, 1.05f, 0.5f, ColorUtil.withAlpha(t.textSecondary, 0.95f), FontStyle.BODY);
        // a line of light under it
        float lw = 70f * sm((time - 0.1f) / 0.6f);
        int c = ColorUtil.withAlpha(t.glow, 0.8f), clear = c & 0x00FFFFFF;
        Render2D.gradientRect(ctx, cx - lw, H * 0.52f + 12f, lw, 0.7f, clear, c, c, clear);
        Render2D.gradientRect(ctx, cx, H * 0.52f + 12f, lw, 0.7f, c, clear, clear, c);
        Render2D.popAlpha();
    }

    /** A title and lines ({@code sub}, split on '|') that light up one by one, each with a small lotus. */
    private void notes(DrawContext ctx, Theme t, float cx, float H) {
        float a = sm(time / 0.5f);
        Render2D.pushAlpha(a);
        big(ctx, text, cx, H * 0.25f + (1 - a) * 5f, 1.9f, 5f, t.text, FontStyle.HEADER);
        float lw = 80f * sm((time - 0.1f) / 0.6f);
        int c = ColorUtil.withAlpha(t.glow, 0.8f), clear = c & 0x00FFFFFF;
        Render2D.gradientRect(ctx, cx - lw, H * 0.25f + 14f, lw, 0.7f, clear, c, c, clear);
        Render2D.gradientRect(ctx, cx, H * 0.25f + 14f, lw, 0.7f, c, clear, clear, c);
        Render2D.popAlpha();
        String[] lines = sub.split("\\|");
        Model[] ms = Model.values();
        float y0 = H * 0.25f + 44f, step = Math.min(27f, (H * 0.8f - y0) / Math.max(1, lines.length));
        float widest = 0f;
        for (String l : lines) widest = Math.max(widest, FontRenderer.width(l, FontStyle.BODY) * 1.2f);
        float left = cx - (widest + 14f) / 2f + 4f;
        for (int i = 0; i < lines.length; i++) {
            float b = sm((time - 0.6f - i * 0.45f) / 0.5f);
            if (b < 0.01f) continue;
            float y = y0 + i * step;
            Model m = ms[i % 4];
            Render2D.pushAlpha(b);
            LotusGlow.still(ctx, m, left + (1 - b) * -8f, y + 6f, 9f, LotusGlow.ink(t, m), time + i, 0f);
            float phys = Render2D.physicalScale();
            var mm = ctx.getMatrices();
            mm.push();
            mm.translate(left + 14f + (1 - b) * -8f, y - 2f, 0f);
            mm.scale(1.2f, 1.2f, 1f);
            Render2D.setPhysicalScale(phys * 1.2f);
            FontManager.setPhysicalScale(phys * 1.2f);
            FontRenderer.draw(ctx, lines[i], 0f, 0f, ColorUtil.lerp(t.text, t.textSecondary, 0.15f), FontStyle.BODY);
            Render2D.setPhysicalScale(phys);
            FontManager.setPhysicalScale(phys);
            mm.pop();
            Render2D.popAlpha();
        }
    }

    private void outro(DrawContext ctx, Theme t, float cx, float H) {
        float k = H * 0.24f;
        float lift = sm((time - 2.3f) / 1.0f) * H * 0.07f;
        bloom(ctx, t, Model.OBLIVION, cx, H * 0.57f - lift, k, time * 1.05f, true);
        float a = sm((time - 2.5f) / 0.8f);
        if (a > 0.01f) {
            Render2D.pushAlpha(a);
            big(ctx, "Wraith", cx, H * 0.67f - lift * 0.4f + (1 - a) * 6f, 3.4f, 0f, ColorUtil.lerp(t.text, t.accent, 0.4f), FontStyle.wordmark(t));
            Render2D.popAlpha();
        }
        float b2 = sm((time - 3.2f) / 0.8f);
        if (b2 > 0.01f) {
            Render2D.pushAlpha(b2);
            big(ctx, "NEXUS  ·  SENTINEL  ·  REVENANT  ·  OBLIVION", cx, H * 0.8f, 1.1f, 3f, ColorUtil.withAlpha(t.textSecondary, 0.9f), FontStyle.SMALL);
            Render2D.popAlpha();
        }
    }
}
