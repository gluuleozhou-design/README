package dev.wraith.gui.widget;

import dev.wraith.animation.Animation;
import dev.wraith.animation.Ease;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.gui.UiSounds;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.setting.ChoiceSetting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/** Popup list of options, drawn above everything else while open. */
public final class Dropdown extends Widget {
    private static final float ITEM = 15f;
    private final ChoiceSetting choice;
    private final Animation open = new Animation(0f, 180f, Ease.OUT_CUBIC);
    private final float[] hover;
    private final UiSounds.HoverIndex hoverTick = new UiSounds.HoverIndex();
    private boolean closing;

    public Dropdown(ChoiceSetting choice, float anchorX, float anchorY, float anchorW, float screenH) {
        this.choice = choice;
        this.hover = new float[choice.getOptions().size()];
        float wMax = anchorW;
        for (String o : choice.getOptions()) wMax = Math.max(wMax, FontRenderer.width(o, FontStyle.LABEL) + 28f);
        float hh = choice.getOptions().size() * ITEM + 6f;
        float yy = anchorY + 3f;
        if (yy + hh > screenH - 4f) yy = Math.max(4f, anchorY - 3f - hh - 16f);
        setBounds(anchorX + anchorW - wMax, yy, wMax, hh);
        open.play(0f, 1f);
    }

    public void close() {
        if (closing) return;
        closing = true;
        open.animateTo(0f, 120f, Ease.IN);
    }

    public boolean finished() { return closing && open.isDone(); }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        if (finished()) {
            if (GuiState.overlay == this) GuiState.overlay = null;
            return;
        }
        Theme t = Ui.theme();
        float a = open.get();
        float hh = h * (0.85f + 0.15f * a);
        float r = Ui.r(Ui.R_CONTROL + 1f);
        Render2D.pushAlpha(a);
        Render2D.batch(ctx, () -> {
            Render2D.shadow(ctx, x, y, w, hh, r, 12f, ColorUtil.withAlpha(0xFF000000, 0.5f));
            Render2D.round(ctx, x, y, w, hh, r, r, r, r, t.raised, t.surface, true);
            Render2D.outline(ctx, x, y, w, hh, r, 1f, ColorUtil.withAlpha(t.accent, 0.3f));
        });
        int over = -1;
        for (int i = 0; i < hover.length; i++) {
            float iy = y + 3f + i * ITEM;
            if (iy + ITEM > y + hh) break;
            boolean hv = !closing && mx >= x && mx < x + w && my >= iy && my < iy + ITEM;
            if (hv) over = i;
            hover[i] += ((hv ? 1f : 0f) - hover[i]) * Math.min(1f, dt * 18f);
            boolean sel = i == choice.getIndex();
            if (hover[i] > 0.01f || sel) {
                int fill = sel ? ColorUtil.withAlpha(t.accent, 0.14f + 0.06f * hover[i]) : ColorUtil.withAlpha(t.text, 0.06f * hover[i]);
                Render2D.round(ctx, x + 3f, iy, w - 6f, ITEM, Ui.r(Ui.R_CHIP), fill);
            }
            int c = sel ? t.accent : ColorUtil.lerp(t.textSecondary, t.text, hover[i]);
            FontRenderer.drawV(ctx, choice.getOptions().get(i), x + 9f, iy + ITEM / 2f, c, FontStyle.LABEL);
            if (sel) IconRenderer.draw(ctx, Icon.CHECK, x + w - 16f, iy + ITEM / 2f - 3.5f, 7f, t.accent);
        }
        hoverTick.update(over);
        Render2D.popAlpha();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (closing) return false;
        if (!hovered(mx, my)) {
            close();
            return true; // swallow the click that dismisses the popup
        }
        int i = (int) ((my - y - 3f) / ITEM);
        if (i >= 0 && i < hover.length) {
            choice.setIndex(i);
            UiSounds.click();
            close();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double amount) {
        close();
        return false;
    }
}
