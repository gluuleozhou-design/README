package dev.wraith.gui.setting;

import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.gui.widget.Slider;
import dev.wraith.setting.NumberSetting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

public final class NumberRow extends SettingRow {
    private final NumberSetting n;
    private final Slider slider;

    NumberRow(NumberSetting n) {
        super(n);
        this.n = n;
        this.slider = new Slider(n);
    }

    @Override
    public float fullHeight() { return 27f; }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float cy = y + 8f;
        drawLabel(ctx, t, mx, my, cy, dt);
        int vc = slider.isDragging() ? t.accent : ColorUtil.lerp(t.textSecondary, t.text, hover.get());
        float vw = FontRenderer.width(n.format(), FontStyle.MONO);
        FontRenderer.drawRight(ctx, n.format(), x + w, cy, vc, FontStyle.MONO);
        float f = dev.wraith.model.Tuning.factor(n);
        if (Math.abs(f - 1f) > 0.001f) { // the active model leans this one: say by how much, in the model's shade of the theme
            dev.wraith.model.Model m = dev.wraith.model.Models.current();
            int mcol = dev.wraith.model.ModelLook.shade(t, m);
            String tag = m.title.toUpperCase() + " \u00d7" + String.format(java.util.Locale.ROOT, "%.2f", f);
            float tw = FontRenderer.width(tag, FontStyle.SMALL) + 8f, tx = x + w - vw - 6f - tw;
            dev.wraith.render.Render2D.round(ctx, tx, cy - 5f, tw, 10f, 5f, ColorUtil.withAlpha(mcol, 0.16f));
            FontRenderer.drawCentered(ctx, tag, tx + tw / 2f, cy, ColorUtil.lerp(mcol, 0xFFFFFFFF, 0.3f), FontStyle.SMALL);
        }
        slider.render(ctx, t, x + 1f, y + 19.5f, w - 2f, hovered(mx, my), dt);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!hovered(mx, my) || button != 0) return false;
        if (my < y + 13f) return true;
        if (slider.mouseClicked(mx, y + 19.5f, button)) GuiState.dragging = this;
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button) {
        slider.mouseDragged(mx);
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        slider.release();
        return true;
    }
}
