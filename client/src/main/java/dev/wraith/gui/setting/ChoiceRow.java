package dev.wraith.gui.setting;

import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.gui.UiSounds;
import dev.wraith.gui.widget.Dropdown;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.setting.ChoiceSetting;
import dev.wraith.setting.Setting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * Mode and enum settings. Short option lists render as a segmented control; longer ones as a
 * chip that opens a dropdown.
 */
public final class ChoiceRow extends SettingRow {
    private final ChoiceSetting choice;
    private final Smooth segX = new Smooth(-1f, 18f);
    private final Smooth chipHover = new Smooth(0f, 18f);
    private Dropdown dropdown;
    private float chipX, chipW;
    private boolean segmented;
    private float segStart, segWidth;

    ChoiceRow(Setting<?> s) {
        super(s);
        this.choice = (ChoiceSetting) s;
    }

    @Override
    public float fullHeight() { return 19f; }

    private float segmentWidth() {
        float m = 0f;
        for (String o : choice.getOptions()) m = Math.max(m, FontRenderer.width(o, FontStyle.SMALL));
        return m + 12f;
    }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float cy = y + h / 2f;
        drawLabel(ctx, t, mx, my, cy, dt);
        int n = choice.getOptions().size();
        float sw = segmentWidth();
        float labelW = FontRenderer.width(label, FontStyle.LABEL);
        segmented = n <= 3 && sw * n + 4f <= w - labelW - 16f;
        float ch = 13f;
        float r = Ui.r(Ui.R_CHIP);
        if (segmented) {
            segWidth = sw;
            segStart = x + w - sw * n - 4f;
            float bx = segStart - 2f, bw = sw * n + 4f;
            float target = segStart + sw * choice.getIndex();
            if (segX.get() < 0f) segX.set(target);
            float px = segX.update(target, dt);
            Render2D.batch(ctx, () -> {
                Render2D.round(ctx, bx, cy - ch / 2f, bw, ch, r + 1f, ColorUtil.withAlpha(t.background, 0.7f));
                Render2D.outline(ctx, bx, cy - ch / 2f, bw, ch, r + 1f, 1f, ColorUtil.withAlpha(t.text, 0.07f));
                Render2D.round(ctx, px, cy - ch / 2f + 2f, sw, ch - 4f, r, r, r, r,
                        ColorUtil.withAlpha(t.accentDeep, 0.9f), ColorUtil.withAlpha(t.accent, 0.9f), false);
            });
            for (int i = 0; i < n; i++) {
                float c = segStart + sw * i + sw / 2f;
                float cover = Math.max(0f, 1f - Math.abs(px + sw / 2f - c) / sw);
                FontRenderer.drawCentered(ctx, choice.getOptions().get(i), c, cy,
                        ColorUtil.lerp(t.textSecondary, 0xFFFFFFFF, cover), FontStyle.SMALL);
            }
        } else {
            String v = choice.getOptions().get(choice.getIndex());
            chipW = FontRenderer.width(v, FontStyle.LABEL) + 22f;
            chipX = x + w - chipW;
            boolean hv = mx >= chipX && mx < chipX + chipW && my >= cy - ch / 2f && my < cy + ch / 2f;
            float ho = chipHover.update(hv || dropdown != null && GuiState.overlay == dropdown ? 1f : 0f, dt);
            Render2D.batch(ctx, () -> {
                Render2D.round(ctx, chipX, cy - ch / 2f, chipW, ch, r, ColorUtil.withAlpha(t.background, 0.7f));
                Render2D.outline(ctx, chipX, cy - ch / 2f, chipW, ch, r, 1f, ColorUtil.withAlpha(t.accent, 0.12f + 0.3f * ho));
            });
            FontRenderer.drawV(ctx, v, chipX + 7f, cy, ColorUtil.lerp(t.textSecondary, t.text, ho), FontStyle.LABEL);
            boolean open = dropdown != null && GuiState.overlay == dropdown;
            IconRenderer.draw(ctx, Icon.CHEVRON, chipX + chipW - 12f, cy - 3f, 6f, ColorUtil.lerp(t.textMuted, t.accent, ho), open ? 180f : 0f);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!hovered(mx, my)) return false;
        if (button == 1) {
            choice.cycle(-1);
            UiSounds.click();
            return true;
        }
        if (button != 0) return false;
        int n = choice.getOptions().size();
        if (segmented) {
            int i = (int) ((mx - segStart) / segWidth);
            if (mx >= segStart && i >= 0 && i < n) choice.setIndex(i);
            else choice.cycle(1);
            UiSounds.click();
            return true;
        }
        UiSounds.click();
        dropdown = new Dropdown(choice, chipX, y + h / 2f + 6.5f, chipW, GuiState.screenH);
        GuiState.overlay = dropdown;
        return true;
    }
}
