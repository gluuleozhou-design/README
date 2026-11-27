package dev.wraith.gui.setting;

import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.gui.UiSounds;
import dev.wraith.keybind.Keybind;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.setting.KeybindSetting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;
import org.lwjgl.glfw.GLFW;

/**
 * Keybind chip. Click to listen, then press a key or a mouse button (middle or side buttons).
 * Esc cancels; Backspace or Delete clears the bind.
 */
public final class KeybindRow extends SettingRow {
    private final KeybindSetting k;
    private final Smooth listen = new Smooth(0f, 16f);
    private float chipX, chipW;

    KeybindRow(KeybindSetting k) {
        super(k);
        this.k = k;
    }

    public boolean isListening() { return GuiState.isFocused(this); }

    @Override
    public float fullHeight() { return 19f; }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float cy = y + h / 2f;
        drawLabel(ctx, t, mx, my, cy, dt);
        boolean l = isListening();
        float la = listen.update(l ? 1f : 0f, dt);
        String text = l ? "Press a key" : k.get().displayName();
        chipW = Math.max(34f, FontRenderer.width(text, FontStyle.MONO) + 14f);
        chipX = x + w - chipW;
        float ch = 13f, r = Ui.r(Ui.R_CHIP);
        float pulse = l ? 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 160.0) : 0f;
        boolean none = k.get().isNone();
        Render2D.batch(ctx, () -> {
            if (la > 0.01f) GlowRenderer.glow(ctx, chipX, cy - ch / 2f, chipW, ch, r, 6f, ColorUtil.withAlpha(t.accent, (0.2f + 0.2f * pulse) * la));
            Render2D.round(ctx, chipX, cy - ch / 2f, chipW, ch, r, ColorUtil.withAlpha(t.background, 0.7f));
            Render2D.outline(ctx, chipX, cy - ch / 2f, chipW, ch, r, 1f,
                    ColorUtil.lerp(ColorUtil.withAlpha(t.text, 0.1f + 0.08f * hover.get()), ColorUtil.withAlpha(t.accent, 0.8f), la));
        });
        int tc = l ? ColorUtil.lerp(t.accent, t.text, pulse * 0.4f) : none ? t.textMuted : t.text;
        FontRenderer.drawCentered(ctx, text, chipX + chipW / 2f, cy, tc, FontStyle.MONO);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (isListening()) {
            if (button >= GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
                k.set(Keybind.mouse(button));
                UiSounds.click();
            }
            GuiState.blur();
            return true;
        }
        if (!hovered(mx, my) || button != 0) return false;
        GuiState.focus(this);
        UiSounds.click();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scancode, int modifiers) {
        if (!isListening()) return false;
        switch (key) {
            case GLFW.GLFW_KEY_ESCAPE -> { }
            case GLFW.GLFW_KEY_BACKSPACE, GLFW.GLFW_KEY_DELETE -> k.set(Keybind.NONE);
            default -> k.set(Keybind.key(key));
        }
        UiSounds.bind();
        GuiState.blur();
        GuiState.swallowNextChar();
        return true;
    }
}
