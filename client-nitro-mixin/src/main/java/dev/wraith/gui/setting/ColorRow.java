package dev.wraith.gui.setting;

import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.gui.UiSounds;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.setting.ColorSetting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import dev.wraith.util.MathUtil;
import net.minecraft.client.gui.DrawContext;

/** Colour swatch that expands into an inline HSV picker with hue and alpha bars. */
public final class ColorRow extends SettingRow {
    private static final float HEAD = 19f, PICKER = 72f;
    private final ColorSetting c;
    private final Smooth expand = new Smooth(0f, 16f);
    private boolean open;
    private float hue, sat, val;
    private int lastSeen;
    private enum Drag { NONE, SV, HUE, ALPHA }
    private Drag drag = Drag.NONE;
    private float svX, svY, svS, hueX, alphaX, barY, barH;

    ColorRow(ColorSetting c) {
        super(c);
        this.c = c;
        syncFromSetting();
    }

    private void syncFromSetting() {
        float[] hsv = ColorUtil.toHsv(c.get());
        if (hsv[1] > 0.001f && hsv[2] > 0.001f) hue = hsv[0];
        sat = hsv[1];
        val = hsv[2];
        lastSeen = c.get();
    }

    @Override
    public float fullHeight() { return HEAD + PICKER * expand.get(); }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        if (c.get() != lastSeen && drag == Drag.NONE) syncFromSetting();
        float e = expand.update(open ? 1f : 0f, dt);
        float cy = y + HEAD / 2f;
        float saveH = h;
        h = HEAD;
        drawLabel(ctx, t, mx, my, cy, dt);
        h = saveH;

        int col = c.get();
        String hex = ColorUtil.toHex(col, c.allowsAlpha() && ColorUtil.alpha(col) < 255);
        float hexW = FontRenderer.width(hex, FontStyle.MONO);
        float sw = 13f;
        float sx = x + w - sw;
        float r = Ui.r(Ui.R_CHIP);
        Render2D.batch(ctx, () -> {
            checker(ctx, sx, cy - sw / 2f, sw, sw, r);
            Render2D.round(ctx, sx, cy - sw / 2f, sw, sw, r, col);
            Render2D.outline(ctx, sx, cy - sw / 2f, sw, sw, r, 1f, ColorUtil.withAlpha(t.text, 0.18f));
        });
        FontRenderer.drawRight(ctx, hex, sx - 6f, cy, t.textSecondary, FontStyle.MONO);
        IconRenderer.draw(ctx, Icon.CHEVRON, sx - hexW - 16f, cy - 3f, 6f, t.textMuted, 180f * e);

        if (e <= 0.01f) return;
        Render2D.pushAlpha(MathUtil.clamp01(e * 1.4f - 0.2f));
        float top = y + HEAD + 2f;
        float size = PICKER - 10f;
        svX = x;
        svY = top;
        svS = size;
        hueX = x + size + 8f;
        alphaX = hueX + 14f;
        barY = top;
        barH = size;
        int pure = ColorUtil.fromHsv(hue, 1f, 1f, 255);
        Render2D.batch(ctx, () -> {
            // saturation/value square: white -> hue horizontally, then transparent -> black vertically
            Render2D.gradientRect(ctx, svX, svY, svS, svS, 0xFFFFFFFF, pure, pure, 0xFFFFFFFF);
            Render2D.gradientRect(ctx, svX, svY, svS, svS, 0x00000000, 0x00000000, 0xFF000000, 0xFF000000);
            Render2D.outline(ctx, svX, svY, svS, svS, 1.5f, 1f, ColorUtil.withAlpha(t.text, 0.15f));
            // hue bar
            float seg = barH / 6f;
            for (int i = 0; i < 6; i++) {
                int a = ColorUtil.fromHsv(i / 6f, 1f, 1f, 255), b = ColorUtil.fromHsv((i + 1) / 6f, 1f, 1f, 255);
                Render2D.gradientRect(ctx, hueX, barY + seg * i, 8f, seg + 0.05f, a, a, b, b);
            }
            Render2D.outline(ctx, hueX, barY, 8f, barH, 1.5f, 1f, ColorUtil.withAlpha(t.text, 0.15f));
            if (c.allowsAlpha()) {
                checker(ctx, alphaX, barY, 8f, barH, 0f);
                int opaque = col | 0xFF000000;
                Render2D.gradientRect(ctx, alphaX, barY, 8f, barH, opaque, opaque, opaque & 0x00FFFFFF, opaque & 0x00FFFFFF);
                Render2D.outline(ctx, alphaX, barY, 8f, barH, 1.5f, 1f, ColorUtil.withAlpha(t.text, 0.15f));
            }
            // handles
            float hx = svX + sat * svS, hy = svY + (1f - val) * svS;
            Render2D.ring(ctx, hx, hy, 3f, 1.2f, 0xFFFFFFFF);
            float hueY = barY + hue * barH;
            Render2D.round(ctx, hueX - 1.5f, hueY - 1.5f, 11f, 3f, 1.5f, 0xFFFFFFFF);
            if (c.allowsAlpha()) {
                float ay = barY + (1f - ColorUtil.alpha(col) / 255f) * barH;
                Render2D.round(ctx, alphaX - 1.5f, ay - 1.5f, 11f, 3f, 1.5f, 0xFFFFFFFF);
            }
        });
        float infoX = (c.allowsAlpha() ? alphaX : hueX) + 18f;
        if (infoX + 40f < x + w) {
            FontRenderer.draw(ctx, "Hue " + Math.round(hue * 360f) + "\u00b0", infoX, top + 2f, t.textMuted, FontStyle.SMALL);
            FontRenderer.draw(ctx, "Saturation " + Math.round(sat * 100f) + "%", infoX, top + 13f, t.textMuted, FontStyle.SMALL);
            FontRenderer.draw(ctx, "Brightness " + Math.round(val * 100f) + "%", infoX, top + 24f, t.textMuted, FontStyle.SMALL);
            if (c.allowsAlpha()) FontRenderer.draw(ctx, "Opacity " + Math.round(ColorUtil.alpha(col) / 2.55f) + "%", infoX, top + 35f, t.textMuted, FontStyle.SMALL);
            boolean resetHover = mx >= infoX && mx < infoX + 50f && my >= top + 48f && my < top + 58f;
            FontRenderer.draw(ctx, "Reset colour", infoX, top + 49f, resetHover ? t.accent : t.textSecondary, FontStyle.SMALL);
        }
        Render2D.popAlpha();
    }

    private static void checker(DrawContext ctx, float x, float y, float w, float h, float r) {
        Render2D.round(ctx, x, y, w, h, r, 0xFFBFC4CC);
        float cell = 3f;
        for (float cy = 0; cy < h - 0.01f; cy += cell) {
            for (float cx = ((int) (cy / cell) % 2) * cell; cx < w - 0.01f; cx += cell * 2f) {
                Render2D.rect(ctx, x + cx, y + cy, Math.min(cell, w - cx), Math.min(cell, h - cy), 0xFF8A9099);
            }
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!hovered(mx, my) || button != 0) return false;
        if (my < y + HEAD) {
            open = !open;
            UiSounds.click();
            return true;
        }
        if (!open) return true;
        if (MathUtil.inside(mx, my, svX, svY, svS, svS)) drag = Drag.SV;
        else if (MathUtil.inside(mx, my, hueX - 2f, barY, 12f, barH)) drag = Drag.HUE;
        else if (c.allowsAlpha() && MathUtil.inside(mx, my, alphaX - 2f, barY, 12f, barH)) drag = Drag.ALPHA;
        else {
            float infoX = (c.allowsAlpha() ? alphaX : hueX) + 18f;
            if (mx >= infoX && mx < infoX + 50f && my >= svY + 48f && my < svY + 58f) {
                c.reset();
                syncFromSetting();
                UiSounds.click();
            }
            return true;
        }
        GuiState.dragging = this;
        apply(mx, my);
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button) {
        apply(mx, my);
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        drag = Drag.NONE;
        return true;
    }

    private void apply(double mx, double my) {
        int alpha = ColorUtil.alpha(c.get());
        switch (drag) {
            case SV -> {
                sat = MathUtil.clamp01((float) ((mx - svX) / svS));
                val = 1f - MathUtil.clamp01((float) ((my - svY) / svS));
            }
            case HUE -> hue = MathUtil.clamp((float) ((my - barY) / barH), 0f, 0.9999f);
            case ALPHA -> alpha = Math.round((1f - MathUtil.clamp01((float) ((my - barY) / barH))) * 255f);
            default -> { return; }
        }
        c.set(ColorUtil.fromHsv(hue, sat, val, alpha));
        lastSeen = c.get();
    }
}
