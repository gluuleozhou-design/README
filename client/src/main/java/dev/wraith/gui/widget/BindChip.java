package dev.wraith.gui.widget;

import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.gui.UiSounds;
import dev.wraith.keybind.Keybind;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;
import org.lwjgl.glfw.GLFW;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** Small keybind chip: click, then press a key or mouse button. Esc cancels, Backspace clears. */
public final class BindChip extends Widget {
    private final Supplier<Keybind> get;
    private final Consumer<Keybind> set;
    private final Smooth listen = new Smooth(0f, 16f);
    private final Smooth hover = new Smooth(0f, 18f);
    private final UiSounds.Hover hoverTick = new UiSounds.Hover();

    public BindChip(Supplier<Keybind> get, Consumer<Keybind> set) {
        this.get = get;
        this.set = set;
    }

    public boolean isListening() { return GuiState.isFocused(this); }

    public float preferredWidth() {
        String text = isListening() ? "Press a key" : get.get().isNone() ? "No key" : get.get().displayName();
        return Math.max(40f, FontRenderer.width(text, FontStyle.MONO) + 14f);
    }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        boolean l = isListening();
        float la = listen.update(l ? 1f : 0f, dt);
        hoverTick.update(hovered(mx, my));
        float ho = hover.update(hovered(mx, my) ? 1f : 0f, dt);
        Keybind kb = get.get();
        String text = l ? "Press a key" : kb.isNone() ? "No key" : kb.displayName();
        float r = Ui.r(Ui.R_CHIP);
        float pulse = l ? 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 160.0) : 0f;
        Render2D.batch(ctx, () -> {
            if (la > 0.01f) GlowRenderer.glow(ctx, x, y, w, h, r, 6f, ColorUtil.withAlpha(t.accent, (0.2f + 0.2f * pulse) * la));
            Render2D.round(ctx, x, y, w, h, r, ColorUtil.withAlpha(t.background, 0.7f));
            Render2D.outline(ctx, x, y, w, h, r, 1f,
                    ColorUtil.lerp(ColorUtil.withAlpha(t.text, 0.1f + 0.1f * ho), ColorUtil.withAlpha(t.accent, 0.8f), la));
        });
        int tc = l ? t.accent : kb.isNone() ? t.textMuted : t.text;
        FontRenderer.drawCentered(ctx, text, x + w / 2f, y + h / 2f, tc, FontStyle.MONO);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (isListening()) {
            if (button >= GLFW.GLFW_MOUSE_BUTTON_MIDDLE) set.accept(Keybind.mouse(button));
            GuiState.blur();
            return true;
        }
        if (button != 0 || !hovered(mx, my)) return false;
        GuiState.focus(this);
        UiSounds.click();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scancode, int modifiers) {
        if (!isListening()) return false;
        switch (key) {
            case GLFW.GLFW_KEY_ESCAPE -> { }
            case GLFW.GLFW_KEY_BACKSPACE, GLFW.GLFW_KEY_DELETE -> set.accept(Keybind.NONE);
            default -> set.accept(Keybind.key(key));
        }
        UiSounds.bind();
        GuiState.blur();
        GuiState.swallowNextChar();
        return true;
    }
}
