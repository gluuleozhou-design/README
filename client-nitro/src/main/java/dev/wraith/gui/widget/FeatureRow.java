package dev.wraith.gui.widget;

import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.gui.UiSounds;
import dev.wraith.gui.setting.SettingsList;
import dev.wraith.keybind.Keybind;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.setting.NumberSetting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import dev.wraith.util.MathUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * Full-width row for a module or HUD element: icon, name and description on the left, the
 * switch (and optional inline slider) on the right. Left click toggles, right click expands
 * the row to reveal its settings, middle click pins the module to Favourites. An expanded row
 * shows "Reset to defaults" when anything was changed.
 */
public final class FeatureRow extends Widget {
    public static final float HEAD = 34f;
    private static final float SW_W = 24f, SW_H = 13f, INLINE_W = 72f;

    private final Feature feature;
    private final ToggleSwitch toggle = new ToggleSwitch();
    private final Smooth hover = new Smooth(0f, 16f);
    private final UiSounds.Hover hoverTick = new UiSounds.Hover();
    private final Smooth expand = new Smooth(0f, 14f);
    private final Smooth on = new Smooth(0f, 12f);
    private final Slider inlineSlider;
    private SettingsList settings;
    private boolean expanded;
    private float settingsH;
    private float swX, swY, chevX;
    private boolean draggingInline;
    private float resetY = -1f;

    public FeatureRow(Feature feature) {
        this.feature = feature;
        NumberSetting in = feature.inline();
        this.inlineSlider = in == null ? null : new Slider(in);
        this.on.set(feature.enabled() ? 1f : 0f);
    }

    public Feature feature() { return feature; }

    public boolean isExpanded() { return expanded; }

    public void setExpanded(boolean e) {
        expanded = e;
        if (e && settings == null) settings = new SettingsList(feature.settings());
    }

    /** Height for this frame (advances the expand animation). */
    public float measure(float dt) {
        float e = expand.update(expanded ? 1f : 0f, dt);
        if (settings != null && e > 0.001f) settingsH = settings.measure(dt) + 26f;
        return HEAD + settingsH * e;
    }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        boolean hv = hovered(mx, my);
        boolean headHover = hv && my < y + HEAD;
        hoverTick.update(headHover);
        float ho = hover.update(hv ? 1f : 0f, dt);
        float en = on.update(feature.enabled() ? 1f : 0f, dt);
        float e = expand.get();
        float r = Ui.r(Ui.R_CARD);
        float opacity = dev.wraith.render.BlurRenderer.panelOpacity();

        Render2D.batch(ctx, () -> {
            if (en > 0.01f) GlowRenderer.glow(ctx, x, y, w, h, r, 7f, ColorUtil.withAlpha(t.accent, 0.10f * en));
            Render2D.roundGradient(ctx, x, y, w, h, r,
                    ColorUtil.withAlpha(ColorUtil.lerp(t.surface, t.raised, 0.35f + 0.4f * ho), opacity * 0.92f),
                    ColorUtil.withAlpha(ColorUtil.lerp(t.background, t.surface, 0.6f), opacity * 0.92f), true);
            float plain = 1f - t.gild; // Gilded Obsidian frames its cards in gold instead
            int border = ColorUtil.withAlpha(t.accent, (0.14f + 0.16f * ho + 0.14f * en) * plain);
            Render2D.outline(ctx, x, y, w, h, r, 1f, border, ColorUtil.withAlpha(t.accent, (0.07f + 0.1f * ho + 0.08f * en) * plain), true);
            dev.wraith.render.Gilding.cardEdge(ctx, x, y, w, h, r, Math.max(ho, en), t.gild);
            if (e > 0.01f) {
                Render2D.rect(ctx, x + 12f, y + HEAD, w - 24f, 1f, ColorUtil.withAlpha(t.text, 0.06f * e));
            }
        });

        // icon
        float cy = y + HEAD / 2f;
        int iconColor = ColorUtil.lerp(ColorUtil.lerp(t.textSecondary, t.accent, 0.45f), t.accent, Math.max(en, ho * 0.5f));
        if (en > 0.01f) GlowRenderer.glow(ctx, x + 11f, cy - 6f, 12f, 12f, 6f, 5f, ColorUtil.withAlpha(t.accent, 0.12f * en));
        IconRenderer.draw(ctx, feature.icon(), x + 10.5f, cy - 6.5f, 13f, iconColor);

        // right-hand controls, laid out right to left
        float right = x + w - 12f;
        if (feature.toggleable()) {
            swX = right - SW_W;
            swY = cy - SW_H / 2f;
            toggle.render(ctx, t, swX, swY, SW_W, SW_H, feature.enabled(), headHover && overSwitch(mx, my), dt);
            right = swX - 10f;
        } else {
            swX = right + 1f;
            IconRenderer.draw(ctx, Icon.CHEVRON, right - 9f, cy - 4.5f, 9f, ColorUtil.lerp(t.textMuted, t.accent, ho), 180f * e);
            right -= 19f;
        }
        if (inlineSlider != null) {
            NumberSetting s = feature.inline();
            String v = s.format();
            float vw = Math.max(FontRenderer.width(v, FontStyle.MONO), 22f);
            FontRenderer.drawRight(ctx, v, right, cy, inlineSlider.isDragging() ? t.accent : t.text, FontStyle.MONO);
            right -= vw + 8f;
            inlineSlider.render(ctx, t, right - INLINE_W, cy, INLINE_W, headHover && inlineSlider.hit(mx, my), dt);
            right -= INLINE_W + 12f;
        }
        Keybind kb = feature.keybind();
        if (kb != null && !kb.isNone()) {
            String k = kb.displayName();
            float kw = FontRenderer.width(k, FontStyle.MONO) + 10f;
            float kx = right - kw;
            Render2D.batch(ctx, () -> {
                Render2D.round(ctx, kx, cy - 6f, kw, 12f, Ui.r(Ui.R_CHIP), ColorUtil.withAlpha(t.background, 0.6f));
                Render2D.outline(ctx, kx, cy - 6f, kw, 12f, Ui.r(Ui.R_CHIP), 1f, ColorUtil.withAlpha(t.text, 0.08f));
            });
            FontRenderer.drawCentered(ctx, k, kx + kw / 2f, cy, t.textMuted, FontStyle.MONO);
            right = kx - 8f;
        }
        // expand hint: appears on hover, stays while expanded
        float hint = Math.max(ho, e);
        chevX = right - 8f;
        if (feature.toggleable() && hint > 0.01f && !feature.settings().isEmpty()) {
            Render2D.pushAlpha(hint);
            IconRenderer.draw(ctx, Icon.CHEVRON, chevX, cy - 4f, 8f, ColorUtil.lerp(t.textMuted, t.accent, e), 180f * e);
            Render2D.popAlpha();
            right = chevX - 6f;
        }

        // text
        float tx = x + 34f;
        float avail = Math.max(20f, right - tx);
        int nameColor = ColorUtil.lerp(ColorUtil.lerp(t.textSecondary, t.text, 0.6f), t.text, Math.max(en, ho));
        String nm = FontRenderer.trim(feature.name(), avail - (feature.favorite() ? 12f : 0f) - (feature.nitro() ? 11f : 0f), FontStyle.BODY);
        float nw = FontRenderer.drawV(ctx, nm, tx, y + 12.5f, nameColor, FontStyle.BODY);
        if (feature.favorite()) Render2D.star(ctx, tx + nw + 7f, y + 12.5f, 3.6f, 1.5f, 5, -90f, t.accent);
        if (feature.nitro()) dev.wraith.render.NitroBadge.mark(ctx, tx + nw + (feature.favorite() ? 17f : 6.5f), y + 12.2f, 8.4f, t, 1f);
        FontRenderer.drawV(ctx, FontRenderer.trim(feature.description(), avail, FontStyle.SMALL), tx, y + 23.5f,
                ColorUtil.lerp(t.textMuted, t.textSecondary, 0.5f + 0.5f * ho), FontStyle.SMALL);

        // settings
        if (settings != null && e > 0.01f) {
            settings.setBounds(tx, y + HEAD + 8f, w - 34f - 14f, settingsH);
            Render2D.pushAlpha(MathUtil.clamp01(e * 1.6f - 0.4f));
            settings.render(ctx, e > 0.6f ? mx : -1e6f, e > 0.6f ? my : -1e6f, dt);
            if (feature.changed()) {
                resetY = y + HEAD + settingsH - 12f;
                boolean rh = e > 0.6f && my >= resetY - 4f && my < resetY + 6f && mx >= x + w - 100f && mx < x + w - 10f;
                FontRenderer.drawRight(ctx, "Reset to defaults", x + w - 14f, resetY, rh ? t.accent : t.textMuted, FontStyle.SMALL);
            } else {
                resetY = -1f;
            }
            Render2D.popAlpha();
        }
    }

    private boolean overSwitch(double mx, double my) {
        return mx >= swX - 3 && mx <= swX + SW_W + 3 && my >= swY - 3 && my <= swY + SW_H + 3;
    }

    private void toggleFeature() {
        boolean now = !feature.enabled();
        feature.setEnabled(now);
        // modules play their own on/off sound (keybinds too); HUD elements get the switch sound
        if (!feature.isModule()) UiSounds.toggle(now);
    }

    private void toggleExpanded() {
        if (feature.settings().isEmpty()) return;
        setExpanded(!expanded);
        UiSounds.click();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!hovered(mx, my)) return false;
        if (my >= y + HEAD) {
            if (button == 0 && resetY > 0 && my >= resetY - 4f && my < resetY + 6f && mx >= x + w - 100f && mx < x + w - 10f) {
                feature.resetSettings();
                UiSounds.click();
                return true;
            }
            if (settings != null && expand.get() > 0.6f) settings.mouseClicked(mx, my, button);
            return true;
        }
        if (button == 2 && feature.favoritable()) {
            feature.toggleFavorite();
            UiSounds.toggle(feature.favorite());
            return true;
        }
        if (button == 1) {
            toggleExpanded();
            return true;
        }
        if (button != 0) return true;
        if (inlineSlider != null && inlineSlider.mouseClicked(mx, my, button)) {
            draggingInline = true;
            GuiState.dragging = this;
            return true;
        }
        if (!feature.toggleable()) {
            toggleExpanded();
            return true;
        }
        if (!overSwitch(mx, my) && mx >= chevX - 3 && mx <= chevX + 11 && !feature.settings().isEmpty() && hover.get() > 0.5f) {
            toggleExpanded();
            return true;
        }
        toggleFeature();
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button) {
        if (draggingInline) inlineSlider.mouseDragged(mx);
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (draggingInline) {
            draggingInline = false;
            inlineSlider.release();
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scancode, int modifiers) {
        return settings != null && expanded && settings.keyPressed(key, scancode, modifiers);
    }
}
