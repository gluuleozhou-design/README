package dev.wraith.gui.widget;

import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.render.RenderUtils;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import org.lwjgl.glfw.GLFW;

import java.util.function.Consumer;
import java.util.function.Predicate;

/** Single-line text input with a caret, placeholder, optional icon and live change callback. */
public class TextField extends Widget {
    private String text = "";
    private int caret;
    private final String placeholder;
    private final Icon icon;
    private final int maxLength;
    private Consumer<String> onChange = s -> {};
    private Consumer<String> onSubmit = s -> {};
    private Predicate<Character> filter = c -> c >= 32 && c != 127;
    private final Smooth focusAnim = new Smooth(0f, 16f);
    private final Smooth hover = new Smooth(0f, 18f);
    private final Smooth scrollX = new Smooth(0f, 30f);
    private long lastInput;

    public TextField(String placeholder, Icon icon, int maxLength) {
        this.placeholder = placeholder;
        this.icon = icon;
        this.maxLength = maxLength;
    }

    public TextField onChange(Consumer<String> c) { onChange = c; return this; }

    public TextField onSubmit(Consumer<String> c) { onSubmit = c; return this; }

    public TextField filter(Predicate<Character> f) { filter = f; return this; }

    public String getText() { return text; }

    public void setText(String s) {
        text = s.length() > maxLength ? s.substring(0, maxLength) : s;
        caret = text.length();
        onChange.accept(text);
    }

    public boolean isFocused() { return GuiState.isFocused(this); }

    public void focus() {
        GuiState.focus(this);
        caret = text.length();
        lastInput = System.currentTimeMillis();
    }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float f = focusAnim.update(isFocused() ? 1f : 0f, dt);
        float hv = hover.update(hovered(mx, my) ? 1f : 0f, dt);
        float r = Ui.r(Ui.R_CONTROL);
        Render2D.batch(ctx, () -> {
            if (f > 0.01f) GlowRenderer.glow(ctx, x, y, w, h, r, 6f, ColorUtil.withAlpha(t.accent, 0.22f * f));
            Render2D.round(ctx, x, y, w, h, r, ColorUtil.withAlpha(t.background, 0.7f));
            Render2D.outline(ctx, x, y, w, h, r, 1f, ColorUtil.lerp(ColorUtil.withAlpha(t.text, 0.08f + 0.06f * hv), ColorUtil.withAlpha(t.accent, 0.7f), f));
        });
        float tx = x + 7f;
        float cy = y + h / 2f;
        if (icon != null) {
            IconRenderer.draw(ctx, icon, tx, cy - 4f, 8f, ColorUtil.lerp(t.textMuted, t.accent, f));
            tx += 12f;
        }
        float avail = x + w - 6f - tx;
        if (text.isEmpty()) {
            FontRenderer.drawV(ctx, FontRenderer.trim(placeholder, avail, FontStyle.LABEL), tx, cy, t.textMuted, FontStyle.LABEL);
        }
        float caretX = FontRenderer.width(text.substring(0, caret), FontStyle.LABEL);
        float target = Math.max(0f, caretX - avail + 2f);
        float sx = scrollX.update(target, dt);
        RenderUtils.pushScissor(ctx, tx - 1f, y, avail + 2f, h);
        if (!text.isEmpty()) FontRenderer.drawV(ctx, text, tx - sx, cy, t.text, FontStyle.LABEL);
        if (isFocused()) {
            long since = System.currentTimeMillis() - lastInput;
            boolean on = since < 500 || (since / 530) % 2 == 0;
            if (on) {
                float ch = FontRenderer.capHeight(FontStyle.LABEL) + 3f;
                Render2D.rect(ctx, tx - sx + caretX, cy - ch / 2f, 0.75f, ch, t.accent);
            }
        }
        RenderUtils.popScissor(ctx);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!hovered(mx, my)) {
            if (isFocused() && button == 0) GuiState.blur();
            return false;
        }
        focus();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scancode, int modifiers) {
        if (!isFocused()) return false;
        lastInput = System.currentTimeMillis();
        boolean ctrl = Screen.hasControlDown();
        switch (key) {
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (caret > 0) {
                    dev.wraith.gui.UiSounds.type();
                    int from = ctrl ? wordStart(caret) : caret - 1;
                    text = text.substring(0, from) + text.substring(caret);
                    caret = from;
                    onChange.accept(text);
                }
                return true;
            }
            case GLFW.GLFW_KEY_DELETE -> {
                if (caret < text.length()) {
                    text = text.substring(0, caret) + text.substring(caret + 1);
                    onChange.accept(text);
                }
                return true;
            }
            case GLFW.GLFW_KEY_LEFT -> { caret = ctrl ? wordStart(caret) : Math.max(0, caret - 1); return true; }
            case GLFW.GLFW_KEY_RIGHT -> { caret = Math.min(text.length(), caret + 1); return true; }
            case GLFW.GLFW_KEY_HOME -> { caret = 0; return true; }
            case GLFW.GLFW_KEY_END -> { caret = text.length(); return true; }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> { onSubmit.accept(text); return true; }
            default -> {
                if (ctrl && key == GLFW.GLFW_KEY_V) {
                    String clip = MinecraftClient.getInstance().keyboard.getClipboard();
                    for (char c : clip.toCharArray()) insert(c);
                    return true;
                }
                if (ctrl && key == GLFW.GLFW_KEY_A) {
                    caret = text.length();
                    return true;
                }
                // Swallow everything else while typing so it doesn't trigger shortcuts.
                return key != GLFW.GLFW_KEY_ESCAPE && key != GLFW.GLFW_KEY_TAB;
            }
        }
    }

    private int wordStart(int from) {
        int i = from;
        while (i > 0 && text.charAt(i - 1) == ' ') i--;
        while (i > 0 && text.charAt(i - 1) != ' ') i--;
        return i;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (!isFocused()) return false;
        insert(c);
        return true;
    }

    private void insert(char c) {
        if (!filter.test(c) || text.length() >= maxLength) return;
        dev.wraith.gui.UiSounds.type();
        text = text.substring(0, caret) + c + text.substring(caret);
        caret++;
        lastInput = System.currentTimeMillis();
        onChange.accept(text);
    }
}
