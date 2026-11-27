package dev.wraith.gui;

import dev.wraith.WraithClient;
import dev.wraith.animation.Animation;
import dev.wraith.animation.Ease;
import dev.wraith.config.ClientSettings;
import dev.wraith.font.FontManager;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.render.BlurRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import dev.wraith.util.DeltaClock;
import dev.wraith.util.Log;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/**
 * Base for Wraith's screens: open/close animation (fade + scale from 96%), backdrop blur and
 * dim, the interface scale, tooltips, and notifications drawn on top. Subclasses work in
 * scaled interface units and never touch the vanilla widget system.
 */
public abstract class WraithScreen extends Screen {
    private static boolean blurBroken;

    protected final Screen parent;
    protected final Animation openAnim = new Animation(0f, 300f, Ease.OUT_EXPO);
    private final DeltaClock clock = new DeltaClock();
    private final long openedAt = System.currentTimeMillis();
    private boolean closing;
    private boolean failed;
    protected float scale = 1f;
    /** Screen size in interface units. */
    protected float uiW, uiH;

    protected WraithScreen(Text title, Screen parent) {
        super(title);
        this.parent = parent;
        openAnim.animateTo(1f, 300f, openEase());
        GuiState.reset();
    }

    private static Ease openEase() {
        ClientSettings s = WraithClient.settingsOrNull();
        if (s == null) return Ease.OUT_EXPO;
        return switch (s.openEasing.get()) {
            case "Cubic" -> Ease.OUT_CUBIC;
            case "Back" -> Ease.OUT_BACK;
            case "Elastic" -> Ease.OUT_ELASTIC;
            default -> Ease.OUT_EXPO;
        };
    }

    /** Whether the game behind this screen is blurred (when enabled in settings). */
    protected boolean wantsBlur() { return true; }

    /** Strength of the darkening behind the screen, 0-1. */
    protected float dimStrength() { return 1f; }

    /** Whether this screen follows the Interface scale setting. */
    protected boolean usesUiScale() { return true; }

    /** Smallest interface size the layout needs; the scale shrinks to fit small windows. */
    protected float minW() { return 0f; }

    protected float minH() { return 0f; }

    protected long openedAt() { return openedAt; }

    protected boolean isClosing() { return closing; }

    protected abstract void renderContent(DrawContext ctx, float mx, float my, float dt);

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        // Wraith draws its own backdrop in render().
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        if (failed) return;
        try {
            renderSafely(ctx, mouseX, mouseY);
        } catch (Throwable t) {
            failed = true;
            Log.error("The " + getClass().getSimpleName() + " screen failed to render and was closed", t);
            GuiState.reset();
            if (client != null) client.setScreen(parent);
        }
    }

    private void renderSafely(DrawContext ctx, int mouseX, int mouseY) {
        float dt = clock.tick();
        WraithClient w = WraithClient.get();
        w.themes().update();
        Theme t = w.themes().get();
        ClientSettings s = w.settings();
        float gs = (float) client.getWindow().getScaleFactor();
        computeScale(s);
        GuiState.screenW = uiW;
        GuiState.screenH = uiH;

        float a = Math.max(0f, Math.min(1f, openAnim.get()));
        float linear = openAnim.progress();

        // Backdrop
        ctx.draw();
        if (client.world == null) {
            Render2D.begin(gs);
            Render2D.rect(ctx, 0, 0, width, height, t.background);
        } else if (wantsBlur() && BlurRenderer.blurEnabled() && !blurBroken && (!closing || a > 0.35f)) {
            try {
                applyBlur();
            } catch (Throwable ex) {
                blurBroken = true;
                Log.warn("Menu blur is unavailable ({}); using a tint instead", ex.toString());
            }
        }
        Render2D.begin(gs);
        if (s.dimBackground.get() || blurBroken) {
            float dim = (closing ? a : Math.min(1f, linear * 1.6f)) * dimStrength();
            Render2D.gradientRect(ctx, 0, 0, width, height,
                    ColorUtil.withAlpha(t.background, 0.42f * dim), ColorUtil.withAlpha(t.background, 0.42f * dim),
                    ColorUtil.withAlpha(0xFF000000, 0.58f * dim), ColorUtil.withAlpha(0xFF000000, 0.58f * dim));
        }

        // Content
        MatrixStack ms = ctx.getMatrices();
        ms.push();
        ms.scale(scale, scale, 1f);
        Render2D.begin(gs * scale);
        FontManager.setPhysicalScale(gs * scale);
        float sc = 0.96f + 0.04f * a;
        ms.translate(uiW / 2f, uiH / 2f, 0f);
        ms.scale(sc, sc, 1f);
        ms.translate(-uiW / 2f, -uiH / 2f, 0f);
        Render2D.pushAlpha(a);
        GuiState.tooltip = null;
        float mx = closing ? -1e6f : mouseX / scale, my = closing ? -1e6f : mouseY / scale;
        renderContent(ctx, mx, my, dt);
        if (GuiState.overlay != null) GuiState.overlay.render(ctx, mx, my, dt);
        if (GuiState.tooltip != null && !closing) drawTooltip(ctx, t, GuiState.tooltip, mx, my);
        Render2D.popAlpha();
        ms.pop();

        Render2D.begin(gs);
        FontManager.setPhysicalScale(gs);
        w.notifications().render(ctx);
    }

    private void computeScale(ClientSettings s) {
        float want = usesUiScale() ? s.uiScale.getFloat() : 1f;
        if (minW() > 0f) want = Math.min(want, width / minW());
        if (minH() > 0f) want = Math.min(want, height / minH());
        scale = Math.max(0.5f, want);
        uiW = width / scale;
        uiH = height / scale;
    }

    private void drawTooltip(DrawContext ctx, Theme t, String text, float mx, float my) {
        float tw = Math.min(200f, FontRenderer.width(text, FontStyle.SMALL)) + 12f;
        float th = 14f;
        float x = Math.min(mx + 8f, uiW - tw - 4f), y = my + 12f;
        if (y + th > uiH - 4f) y = my - th - 6f;
        float fx = x, fy = y;
        Render2D.batch(ctx, () -> {
            Render2D.shadow(ctx, fx, fy, tw, th, 4f, 8f, ColorUtil.withAlpha(0xFF000000, 0.45f));
            Render2D.round(ctx, fx, fy, tw, th, Ui.r(4f), t.raised);
            Render2D.outline(ctx, fx, fy, tw, th, Ui.r(4f), 1f, ColorUtil.withAlpha(t.accent, 0.25f));
        });
        FontRenderer.drawV(ctx, FontRenderer.trim(text, 200f, FontStyle.SMALL), fx + 6f, fy + th / 2f, t.textSecondary, FontStyle.SMALL);
    }

    @Override
    public void tick() {
        if (closing && openAnim.isDone()) {
            closing = false;
            onClosed();
            client.setScreen(parent);
        }
    }

    /** Starts the closing animation; the screen is removed once it finishes. */
    @Override
    public void close() {
        if (closing) return;
        closing = true;
        UiSounds.close();
        GuiState.reset();
        openAnim.animateTo(0f, 170f, Ease.IN_CUBIC);
        onClosing();
    }

    /** Called when the close animation starts. */
    protected void onClosing() {
        WraithClient.get().config().saveIfDirty();
    }

    protected void onClosed() {}

    @Override
    public void removed() {
        GuiState.reset();
        WraithClient w = WraithClient.get();
        if (w != null) w.config().saveIfDirty();
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public boolean shouldCloseOnEsc() { return true; }

    // ------------------------------------------------------------------ input, converted to interface units

    protected boolean onMouseClicked(double mx, double my, int button) { return false; }

    protected boolean onMouseReleased(double mx, double my, int button) { return false; }

    protected boolean onMouseDragged(double mx, double my, int button) { return false; }

    protected boolean onMouseScrolled(double mx, double my, double amount) { return false; }

    protected boolean onKeyPressed(int key, int scancode, int modifiers) { return false; }

    protected boolean onCharTyped(char c, int modifiers) { return false; }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (closing) return true;
        double mx = mouseX / scale, my = mouseY / scale;
        if (GuiState.overlay != null && GuiState.overlay.mouseClicked(mx, my, button)) return true;
        if (GuiState.focused != null && GuiState.focused.mouseClicked(mx, my, button)) return true;
        return onMouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        double mx = mouseX / scale, my = mouseY / scale;
        if (GuiState.dragging != null) {
            var d = GuiState.dragging;
            GuiState.dragging = null;
            d.mouseReleased(mx, my, button);
            return true;
        }
        return onMouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        double mx = mouseX / scale, my = mouseY / scale;
        if (GuiState.dragging != null) return GuiState.dragging.mouseDragged(mx, my, button);
        return onMouseDragged(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (closing) return true;
        double mx = mouseX / scale, my = mouseY / scale;
        if (GuiState.overlay != null) GuiState.overlay.mouseScrolled(mx, my, vertical);
        return onMouseScrolled(mx, my, vertical);
    }

    @Override
    public boolean keyPressed(int key, int scancode, int modifiers) {
        if (closing) return true;
        if (GuiState.focused != null && GuiState.focused.keyPressed(key, scancode, modifiers)) return true;
        if (onKeyPressed(key, scancode, modifiers)) return true;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (GuiState.focused != null) {
                GuiState.blur();
                return true;
            }
            close();
            return true;
        }
        return false;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (closing) return true;
        if (System.currentTimeMillis() < GuiState.swallowCharsUntil) return true; // that key was just bound
        if (GuiState.focused != null && GuiState.focused.charTyped(c, modifiers)) return true;
        return onCharTyped(c, modifiers);
    }
}
