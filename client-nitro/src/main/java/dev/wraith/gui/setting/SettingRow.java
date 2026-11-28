package dev.wraith.gui.setting;

import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.gui.widget.Widget;
import dev.wraith.render.Render2D;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ChoiceSetting;
import dev.wraith.setting.ColorSetting;
import dev.wraith.setting.KeybindSetting;
import dev.wraith.setting.NumberSetting;
import dev.wraith.setting.Setting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * One setting's line inside a settings list. The concrete control is picked from the setting's
 * type by {@link #create}, so new settings need no GUI code.
 */
public abstract class SettingRow extends Widget {
    protected final Setting<?> setting;
    protected String label;
    private final Smooth visibility;
    protected final Smooth hover = new Smooth(0f, 18f);

    protected SettingRow(Setting<?> setting) {
        this.setting = setting;
        this.label = setting.getName();
        this.visibility = new Smooth(setting.isVisible() ? 1f : 0f, 14f);
    }

    public static SettingRow create(Setting<?> s) {
        if (s instanceof BooleanSetting b) return new BooleanRow(b);
        if (s instanceof NumberSetting n) return new NumberRow(n);
        if (s instanceof ColorSetting c) return new ColorRow(c);
        if (s instanceof KeybindSetting k) return new KeybindRow(k);
        if (s instanceof ChoiceSetting) return new ChoiceRow(s);
        if (s instanceof dev.wraith.setting.BlockListSetting l) return new BlockListRow(l);
        throw new IllegalArgumentException("No control for setting type " + s.getClass().getSimpleName());
    }

    public SettingRow withLabel(String l) {
        this.label = l;
        return this;
    }

    public Setting<?> getSetting() { return setting; }

    /** Height when fully shown. */
    public abstract float fullHeight();

    public float updateVisibility(float dt) { return visibility.update(setting.isVisible() ? 1f : 0f, dt); }

    public float visibility() { return visibility.get(); }

    public boolean interactive() { return visibility.get() > 0.6f; }

    /** Row background on hover and the label, with the description as a tooltip. */
    protected void drawLabel(DrawContext ctx, Theme t, float mx, float my, float cy, float dt) {
        float hv = hover.update(hovered(mx, my) ? 1f : 0f, dt);
        if (hv > 0.01f) {
            Render2D.round(ctx, x - 5f, y, w + 10f, h, Ui.r(Ui.R_CHIP), ColorUtil.withAlpha(t.text, 0.035f * hv));
        }
        float lw = FontRenderer.draw(ctx, label, x, cy - FontRenderer.capHeight(FontStyle.LABEL) / 2f,
                ColorUtil.lerp(t.textSecondary, t.text, hv), FontStyle.LABEL);
        if (setting.isNitro()) dev.wraith.render.NitroBadge.mark(ctx, x + lw + 5.5f, cy - 0.3f, 7.2f, t, 0.75f + 0.25f * hv);
        if (hovered(mx, my) && mx < x + lw + 4f && !setting.getDescription().isEmpty()) GuiState.tooltip = setting.getDescription();
    }
}
