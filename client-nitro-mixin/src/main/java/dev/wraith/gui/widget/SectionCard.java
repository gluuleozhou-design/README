package dev.wraith.gui.widget;

import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.setting.SettingsList;
import dev.wraith.render.BlurRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

/** A titled card holding a settings list. */
public final class SectionCard extends Widget {
    private static final float TITLE = 20f, PAD = 12f;
    private final String title;
    private final SettingsList list;
    private float listH;

    public SectionCard(String title, SettingsList list) {
        this.title = title;
        this.list = list;
    }

    public float measure(float dt) {
        listH = list.measure(dt);
        return TITLE + listH + PAD;
    }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float r = Ui.r(Ui.R_CARD);
        float o = BlurRenderer.panelOpacity();
        Render2D.batch(ctx, () -> {
            Render2D.roundGradient(ctx, x, y, w, h, r, ColorUtil.withAlpha(ColorUtil.lerp(t.surface, t.raised, 0.3f), o * 0.92f),
                    ColorUtil.withAlpha(ColorUtil.lerp(t.background, t.surface, 0.6f), o * 0.92f), true);
            Render2D.outline(ctx, x, y, w, h, r, 1f, ColorUtil.withAlpha(t.accent, 0.16f), ColorUtil.withAlpha(t.accent, 0.07f), true);
        });
        FontRenderer.drawV(ctx, title, x + PAD, y + 11f, t.accent, FontStyle.SMALL);
        list.setBounds(x + PAD, y + TITLE, w - PAD * 2f, listH);
        list.render(ctx, mx, my, dt);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        return hovered(mx, my) && list.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scancode, int modifiers) { return list.keyPressed(key, scancode, modifiers); }
}
