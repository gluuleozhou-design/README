package dev.wraith.hud.elements;

import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.hud.HudElement;
import dev.wraith.model.Intent;
import dev.wraith.model.Model;
import dev.wraith.model.ModelLook;
import dev.wraith.model.Models;
import dev.wraith.model.Sense;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * The model's read of the fight, live: its lotus, its name and what it's doing right now
 * (Survive, Regroup, Hold, Pressure, Punish, Chain, All in), with a thin bar for how the exchange is
 * going. Shown while a model other than Nexus is on and someone is near.
 */
public final class ModelElement extends HudElement {
    private static final float H = 14f, PAD = 5f, MARK = 9f;
    private float shownMomentum, flash;
    private Intent lastIntent = Intent.HOLD;

    public ModelElement() {
        super("model", "Model", "Your model and what it's doing in the fight right now", Icon.LOGO, true,
                AnchorX.CENTER, AnchorY.BOTTOM, 0f, -58f);
    }

    @Override
    public boolean isVisible() {
        return super.isVisible() && Models.current() != Model.NEXUS && Sense.focus() != null;
    }

    private static String word(boolean editor) {
        if (Sense.focus() == null) return editor ? "All in" : "";
        return Sense.intent().title;
    }

    @Override
    public void measure(boolean editor) {
        Model m = Models.current() == Model.NEXUS && editor ? Model.OBLIVION : Models.current();
        width = PAD + MARK + 4f + FontRenderer.widthSpaced(m.title.toUpperCase(), 1.2f, FontStyle.SMALL) + 6f
                + FontRenderer.width(word(editor), FontStyle.BODY) + PAD;
        height = H;
    }

    @Override
    public void render(DrawContext ctx, Theme t, float dt, boolean editor) {
        Model m = Models.current() == Model.NEXUS && editor ? Model.OBLIVION : Models.current();
        Intent in = Sense.focus() == null ? Intent.ALL_IN : Sense.intent();
        if (in != lastIntent) {
            flash = 1f;
            lastIntent = in;
        }
        flash = Math.max(0f, flash - dt * 2.5f);
        float mo = Sense.focus() == null ? 0.4f : Sense.mind().momentum();
        shownMomentum += (mo - shownMomentum) * Math.min(1f, dt * 6f);
        int shade = ModelLook.shade(t, m);
        float heat = in.ordinal() / (float) (Intent.values().length - 1); // 0 survive .. 1 all in
        int word = in.defensive() ? ColorUtil.lerp(t.textSecondary, t.danger, in == Intent.SURVIVE ? 0.6f : 0.25f)
                : ColorUtil.lerp(t.text, ColorUtil.brighten(shade, 0.35f), Math.max(0f, heat - 0.4f) * 1.6f);
        float r = Ui.r(4.5f);
        Render2D.batch(ctx, () -> {
            Render2D.shadow(ctx, 0, 0, width, height, r, 6f, ColorUtil.withAlpha(0xFF000000, 0.22f));
            Render2D.roundGradient(ctx, 0, 0, width, height, r, ColorUtil.withAlpha(t.raised, 0.8f),
                    ColorUtil.withAlpha(t.background, 0.84f), true);
            Render2D.outline(ctx, 0, 0, width, height, r, 1f, ColorUtil.withAlpha(shade, 0.18f + 0.4f * flash),
                    ColorUtil.withAlpha(shade, 0.05f), true);
            // the exchange: a hairline from the middle, right when you're winning it
            float mid = width / 2f, len = Math.abs(shownMomentum) * (width / 2f - r);
            float bx = shownMomentum >= 0 ? mid : mid - len;
            int bar = shownMomentum >= 0 ? shade : t.danger;
            Render2D.rect(ctx, bx, height - 1.6f, len, 0.9f, ColorUtil.withAlpha(bar, 0.75f));
        });
        if (in.committed()) GlowRenderer.dot(ctx, PAD + MARK / 2f, H / 2f, MARK * 0.45f, MARK * (0.9f + 0.4f * flash), ColorUtil.withAlpha(shade, 0.5f));
        IconRenderer.draw(ctx, Icon.LOGO, PAD, H / 2f - MARK / 2f, MARK, shade);
        float x = PAD + MARK + 4f;
        x += FontRenderer.drawSpaced(ctx, m.title.toUpperCase(), x, H / 2f, 1.2f, ColorUtil.lerp(t.textMuted, shade, 0.7f), FontStyle.SMALL) + 6f;
        FontRenderer.drawV(ctx, word(editor), x, H / 2f, word, FontStyle.BODY);
    }
}
