package dev.wraith.hud.elements;

import dev.wraith.WraithClient;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.hud.HudElement;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Icon;
import dev.wraith.render.LotusRenderer;
import dev.wraith.render.ParticleSystem;
import dev.wraith.render.Render2D;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/** The Wraith wordmark: the lotus, flowing script with a travelling shimmer, and motes. */
public final class WatermarkElement extends HudElement {
    private static final String WORD = "Wraith";
    private static final float SPACING = 0f;

    public final ModeSetting style = add(new ModeSetting("Style", "Bare wordmark or a glass pill", "Wordmark", "Wordmark", "Pill"));
    public final BooleanSetting icon = add(new BooleanSetting("Flower icon", "Show the lotus before the name", true));
    public final BooleanSetting shimmer = add(new BooleanSetting("Shimmer", "A slow highlight that sweeps across the name", true));
    public final BooleanSetting glow = add(new BooleanSetting("Glow", "Soft halo behind the name", true));

    private final ParticleSystem motes = new ParticleSystem();
    private float time;

    public WatermarkElement() {
        super("watermark", "Watermark", "The WRAITH wordmark", Icon.LOGO, true, AnchorX.LEFT, AnchorY.TOP, 0f, 0f);
    }

    private boolean pill() { return style.is("Pill"); }

    private float pad() { return pill() ? 7f : 2f; }

    @Override
    public void measure(boolean editor) {
        float w = FontRenderer.widthSpaced(WORD, SPACING, FontStyle.wordmark(Ui.theme()));
        if (icon.get()) w += 16f;
        width = w + pad() * 2f;
        height = FontRenderer.capHeight(FontStyle.wordmark(Ui.theme())) + (pill() ? 9f : 6f);
        wordH = height;
        if (nitro()) width += 46f; // the tag sits beside the wordmark, so nothing below has to move
    }

    private float wordH;

    /** Nitro: the tag sits under the wordmark (Settings › Appearance › Nitro). */
    private static boolean nitro() {
        var s = WraithClient.settingsOrNull();
        return s == null || s.nitroWatermark.get();
    }

    @Override
    public void render(DrawContext ctx, Theme t, float dt, boolean editor) {
        time += dt;
        float cy = wordH / 2f;
        float textW = FontRenderer.widthSpaced(WORD, SPACING, FontStyle.wordmark(Ui.theme()));
        float x = pad();

        if (pill()) {
            float r = Ui.r(5.5f);
            Render2D.batch(ctx, () -> {
                Render2D.shadow(ctx, 0, 0, width, height, r, 7f, ColorUtil.withAlpha(0xFF000000, 0.25f));
                Render2D.roundGradient(ctx, 0, 0, width, height, r, ColorUtil.withAlpha(t.raised, 0.8f),
                        ColorUtil.withAlpha(t.background, 0.85f), true);
                Render2D.outline(ctx, 0, 0, width, height, r, 1f, ColorUtil.withAlpha(t.accent, 0.22f),
                        ColorUtil.withAlpha(t.text, 0.03f), true);
            });
        }

        float textX = x + (icon.get() ? 16f : 0f);
        if (glow.get()) {
            float breathe = 0.75f + 0.25f * (float) Math.sin(time * 1.6f);
            GlowRenderer.glow(ctx, textX, cy - 3f, textW, 6f, 3f, 10f, ColorUtil.withAlpha(t.glow, 0.13f * breathe));
        }

        if (WraithClient.settingsOrNull() == null || WraithClient.settingsOrNull().hudParticles.get()) {
            motes.ambient(dt, textX - 2f, -2f, textW + 4f, height + 2f, 2.2f, t.glow);
        }
        motes.update(dt);
        motes.render(ctx);

        if (icon.get()) {
            float bob = (float) Math.sin(time * 2.1f) * 0.5f;
            LotusRenderer.still(ctx, x + 7f, cy + 1.4f + bob, 6.9f, t);
        }

        float phase = shimmer.get() ? (time % 5.5f) / 2.0f : -1f;
        int base = ColorUtil.lerp(t.text, t.accent, 0.35f);
        FontRenderer.drawShimmer(ctx, WORD, textX, cy, SPACING, base, ColorUtil.brighten(t.glow, 0.55f), phase, FontStyle.wordmark(t));
        if (nitro()) {
            var ms = ctx.getMatrices();
            ms.push();
            ms.translate(textX + textW + 26f, cy + 0.5f, 0f);
            ms.scale(0.55f, 0.55f, 1f);
            dev.wraith.render.NitroBadge.draw(ctx, 0f, 0f, t, time - 0.3f, time, 1f);
            ms.pop();
        }
    }
}
