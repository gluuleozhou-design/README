package dev.wraith.gui;

import dev.wraith.WraithClient;
import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.model.Model;
import dev.wraith.model.Models;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Lotus;
import dev.wraith.render.LotusRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.render.ThemeAmbience;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import dev.wraith.util.MathUtil;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/**
 * The model picker: the lotus in the middle, two models either side. Hovering previews a model's
 * flower; picking one makes its lotus burst open, with a shockwave, and the client takes on its
 * personality straight away. Every model wears your theme's colour, each in its own shade of it.
 */
public final class ModelScreen extends WraithScreen {
    private static final Model[] ORDER = {Model.NEXUS, Model.SENTINEL, Model.REVENANT, Model.OBLIVION};

    private final ThemeAmbience ambience = new ThemeAmbience();
    private final Smooth[] hover = new Smooth[4];
    private final Smooth[] chosen = new Smooth[4];
    private final Smooth tint = new Smooth(0f, 6f);
    private final float[] cx = new float[4], cy = new float[4];
    private float cw, ch, wx, wy, ww, wh, time;
    /** Seconds since the last pick (drives the bloom), and the colour it's blending from. */
    private float since = 99f;
    private Model fromModel, toModel;
    private Model shown;
    private int hovered = -1;
    private final UiSounds.HoverIndex hoverTick = new UiSounds.HoverIndex();

    public ModelScreen(Screen parent) {
        super(Text.literal("Model"), parent);
        Models.refresh();
        for (int i = 0; i < 4; i++) {
            hover[i] = new Smooth(0f, 14f);
            chosen[i] = new Smooth(ORDER[i] == Models.current() ? 1f : 0f, 10f);
        }
        shown = Models.current();
        fromModel = toModel = shown;
        since = 0f; // open with the current model's bloom
    }

    @Override
    protected float minW() { return 520f; }

    @Override
    protected float minH() { return 340f; }

    private void layout() {
        ww = MathUtil.clamp(uiW * 0.78f, 500f, 820f);
        wh = MathUtil.clamp(uiH * 0.82f, 330f, 500f);
        ww = Math.min(ww, uiW - 10f);
        wh = Math.min(wh, uiH - 10f);
        wx = (uiW - ww) / 2f;
        wy = (uiH - wh) / 2f;
        cw = Math.min(200f, ww * 0.27f);
        ch = Math.min(116f, (wh - 110f) / 2f - 6f);
        float left = wx + 18f, right = wx + ww - 18f - cw, gap = 12f;
        float top = wy + (wh - (2f * ch + gap)) / 2f + 10f;
        cx[0] = left; cy[0] = top;
        cx[1] = left; cy[1] = top + ch + gap;
        cx[2] = right; cy[2] = top;
        cx[3] = right; cy[3] = top + ch + gap;
    }

    private int at(float mx, float my) {
        for (int i = 0; i < 4; i++) if (mx >= cx[i] && mx < cx[i] + cw && my >= cy[i] && my < cy[i] + ch) return i;
        return -1;
    }

    @Override
    protected void renderContent(DrawContext ctx, float mx, float my, float dt) {
        time += dt;
        since += dt * dev.wraith.animation.Animations.speed();
        layout();
        Theme t = Ui.theme();
        Model cur = Models.current();
        hovered = at(mx, my);
        hoverTick.update(hovered);
        Model preview = hovered >= 0 ? ORDER[hovered] : cur;
        float r = Ui.r(Ui.R_WINDOW);
        int mc = ColorUtil.lerp(col(t, fromModel), col(t, toModel), MathUtil.clamp01(since / 0.6f));

        // window, lit from the middle in the model's colour
        float o = dev.wraith.render.BlurRenderer.panelOpacity();
        Render2D.batch(ctx, () -> {
            Render2D.shadow(ctx, wx, wy, ww, wh, r, 26f, ColorUtil.withAlpha(0xFF000000, 0.55f));
            Render2D.roundGradient(ctx, wx, wy, ww, wh, r, ColorUtil.withAlpha(ColorUtil.lerp(t.background, t.surface, 0.55f), o),
                    ColorUtil.withAlpha(t.background, Math.min(1f, o + 0.03f)), true);
            dev.wraith.render.Gilding.texture(ctx, wx, wy, ww, wh, r, t.gild);
            Render2D.glowDot(ctx, wx + ww / 2f, wy + wh * 0.47f, 70f, 90f, ColorUtil.withAlpha(mc, 0.07f)); // light from the middle
            Render2D.outline(ctx, wx, wy, ww, wh, r, 1f, ColorUtil.withAlpha(mc, 0.45f * (1f - t.gild)), ColorUtil.withAlpha(t.accent, 0.08f * (1f - t.gild)), true);
        });
        ambience.tick(dt, wx, wy, ww, wh, t);
        dev.wraith.render.RenderUtils.pushScissor(ctx, wx, wy, ww, wh);
        ambience.render(ctx, wx, wy, ww, wh, t);
        dev.wraith.render.RenderUtils.popScissor(ctx);

        // header
        float mid = wx + ww / 2f;
        float tw = FontRenderer.widthSpaced("MODEL", 3f, FontStyle.SMALL);
        FontRenderer.drawSpaced(ctx, "MODEL", mid - tw / 2f, wy + 20f, 3f, ColorUtil.withAlpha(t.textMuted, 0.95f), FontStyle.SMALL);
        FontRenderer.drawCentered(ctx, "Choose how Wraith fights", mid, wy + 36f, t.textSecondary, FontStyle.BODY);

        // the lotus: blooms open on a pick, otherwise previews what you're pointing at
        float lotusY = wy + wh * 0.56f, k = Math.min(84f, wh * 0.2f);
        Lotus.Form keep = Lotus.form();
        if (preview != shown && since > 1.4f) { shown = preview; }
        Lotus.use(Lotus.forModel(since < 1.4f ? cur : shown));
        int petal = col(t, since < 1.4f ? cur : shown);
        int glow = LotusRenderer.glowColor(t, since < 1.4f ? cur : shown);
        Model on = since < 1.4f ? cur : shown;
        var ink = dev.wraith.render.LotusGlow.ink(t, on);
        Render2D.glowDot(ctx, mid, lotusY - k * 0.35f, k * 0.4f, k * 0.8f, ColorUtil.withAlpha(glow, 0.10f + 0.04f * (float) Math.sin(time * 1.6f)));
        float lt = 0.26f + since * 1.6f; // the bloom runs at 1.6x the lotus clock
        if (since < Lotus.END) {
            // the pick: the model's own intro (lightning, shields, blades or light) around an edge-lit bloom
            dev.wraith.render.ModelFx.introBack(ctx, on, mid, lotusY, k, lt, ink);
            dev.wraith.render.vector.ShapeBuilder b = new dev.wraith.render.vector.ShapeBuilder();
            Lotus.scene(b, mid, lotusY, k, Math.min(Lotus.END, lt), petal, glow, Math.max(0.032f * k, 1.8f * Render2D.px()), false);
            Render2D.parts(ctx, b.parts(), 0f, 0f, 1f, null);
            dev.wraith.render.LotusGlow.bloom(ctx, on, mid, lotusY, k, lt, ink);
            dev.wraith.render.ModelFx.introFront(ctx, on, mid, lotusY, k, lt, ink);
            dev.wraith.render.ModelFx.aura(ctx, on, mid, lotusY, k, time, ink, MathUtil.clamp01((lt - Lotus.FLASH) / 0.6f));
        } else {
            dev.wraith.render.ModelFx.aura(ctx, on, mid, lotusY, k, time, ink, 1f);
            dev.wraith.render.LotusGlow.still(ctx, on, mid, lotusY, k * Lotus.breathe(time + Lotus.END), ink, time, 0f);
        }
        Lotus.use(keep);

        // the chosen model's name under the flower
        Model named = hovered >= 0 ? ORDER[hovered] : cur;
        String title = named.title.toUpperCase();
        float nw = FontRenderer.widthSpaced(title, 2.2f, FontStyle.HEADER);
        FontRenderer.drawSpaced(ctx, title, mid - nw / 2f, lotusY + k * 0.78f, 2.2f, ColorUtil.lerp(col(t, named), 0xFFFFFFFF, 0.25f), FontStyle.HEADER);
        String role = (named == cur ? "Active  ·  " : "Click to choose  ·  ") + named.role;
        FontRenderer.drawCentered(ctx, role, mid, lotusY + k * 0.78f + 15f, t.textMuted, FontStyle.SMALL);

        for (int i = 0; i < 4; i++) drawCard(ctx, t, i, dt, cur);
        String foot = "Combat modules follow the active model. The limits on clicks, flicks and reactions never change.";
        FontRenderer.drawCentered(ctx, foot, mid, wy + wh - 16f, ColorUtil.withAlpha(t.textMuted, 0.8f), FontStyle.SMALL);

        if (t.gild > 0.01f) Render2D.batch(ctx, () -> dev.wraith.render.Gilding.lining(ctx, wx, wy, ww, wh, r, time, t.gild));
    }

    private void drawCard(DrawContext ctx, Theme t, int i, float dt, Model cur) {
        Model m = ORDER[i];
        float ho = hover[i].update(hovered == i ? 1f : 0f, dt);
        float on = chosen[i].update(m == cur ? 1f : 0f, dt);
        float x = cx[i], y = cy[i] - ho * 1.5f, w = cw, h = ch;
        float r = Ui.r(Ui.R_CARD + 1f);
        int mc = col(t, m);
        Render2D.batch(ctx, () -> {
            if (on > 0.01f) GlowRenderer.glow(ctx, x, y, w, h, r, 12f, ColorUtil.withAlpha(mc, 0.22f * on));
            Render2D.roundGradient(ctx, x, y, w, h, r,
                    ColorUtil.withAlpha(ColorUtil.lerp(t.surface, mc, 0.06f + 0.06f * on + 0.04f * ho), 0.94f),
                    ColorUtil.withAlpha(ColorUtil.lerp(t.background, t.surface, 0.5f), 0.94f), true);
            Render2D.outline(ctx, x, y, w, h, r, 1f, ColorUtil.withAlpha(mc, 0.22f + 0.25f * ho + 0.5f * on),
                    ColorUtil.withAlpha(mc, 0.06f + 0.2f * on), true);
            // stat bars
            float[] st = m.stats();
            float by = y + h - 30f;
            for (int s = 0; s < 3; s++) {
                float bx = x + 12f + s * ((w - 24f) / 3f), bw = (w - 24f) / 3f - 8f;
                Render2D.round(ctx, bx, by + 12f, bw, 3f, 1.5f, ColorUtil.withAlpha(t.text, 0.08f));
                Render2D.round(ctx, bx, by + 12f, Math.max(3f, bw * st[s]), 3f, 1.5f, ColorUtil.withAlpha(mc, 0.75f + 0.25f * on));
            }
        });
        // a small flower of the model in the corner
        LotusRenderer.glow(ctx, m, x + w - 22f, y + 24f, 13f, t, time + i, 0.6f + 0.4f * Math.max(ho, on));
        FontRenderer.draw(ctx, m.title, x + 12f, y + 10f, ColorUtil.lerp(t.text, mc, 0.35f + 0.4f * on), FontStyle.HEADER);
        FontRenderer.drawSpaced(ctx, m.role.toUpperCase(), x + 12f, y + 30f, 1.4f, ColorUtil.withAlpha(mc, 0.85f), FontStyle.SMALL);
        String[] tr = m.traits();
        float ty = y + 44f;
        for (int k = 0; k < 3 && k < tr.length; k++) {
            FontRenderer.draw(ctx, FontRenderer.trim(tr[k], w - 24f, FontStyle.SMALL), x + 12f, ty, t.textSecondary, FontStyle.SMALL);
            ty += 11f;
        }
        String[] labels = {"ATTACK", "DEFENCE", "SPEED"};
        for (int s = 0; s < 3; s++) {
            float bx = x + 12f + s * ((w - 24f) / 3f);
            FontRenderer.draw(ctx, labels[s], bx, y + h - 30f, t.textMuted, FontStyle.SMALL);
        }
        if (on > 0.5f) {
            float bw = FontRenderer.width("ACTIVE", FontStyle.SMALL) + 10f;
            Render2D.round(ctx, x + w - bw - 40f, y + 9f, bw, 11f, 5.5f, ColorUtil.withAlpha(mc, 0.22f * on));
            FontRenderer.drawCentered(ctx, "ACTIVE", x + w - bw / 2f - 40f, y + 14.5f, ColorUtil.lerp(mc, 0xFFFFFFFF, 0.4f), FontStyle.SMALL);
        }
    }

    /** A model's colour: the theme's, in that model's shade. */
    private static int col(Theme t, Model m) { return LotusRenderer.petalColor(t, m); }

    @Override
    protected boolean onMouseClicked(double mx, double my, int button) {
        int i = at((float) mx, (float) my);
        if (i < 0 || button != 0) return false;
        Model m = ORDER[i];
        if (m == Models.current()) {
            UiSounds.click();
            return true;
        }
        fromModel = Models.current();
        toModel = m;
        Models.set(m);
        shown = m;
        since = 0f;
        UiSounds.model(m);
        WraithClient.get().notifications().success("Model: " + m.title, m.role + ". " + m.traits()[0]);
        return true;
    }
}
