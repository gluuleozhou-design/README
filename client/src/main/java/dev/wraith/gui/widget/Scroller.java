package dev.wraith.gui.widget;

import dev.wraith.animation.Smooth;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import dev.wraith.util.MathUtil;
import net.minecraft.client.gui.DrawContext;

/** Smooth, clamped scrolling with a slim scrollbar that fades when idle and can be dragged. */
public final class Scroller {
    private final Smooth offset = new Smooth(0f, 16f);
    private final Smooth barAlpha = new Smooth(0f, 8f);
    private float target;
    private float content, view;
    private long lastActivity;
    private boolean dragging;
    private float dragStartY, dragStartTarget;
    private float barX, barY, barH;

    public float get() { return offset.get(); }

    public void setBounds(float contentHeight, float viewHeight) {
        content = contentHeight;
        view = viewHeight;
        target = MathUtil.clamp(target, 0f, max());
    }

    public float max() { return Math.max(0f, content - view); }

    public void scroll(double amount) {
        target = MathUtil.clamp(target - (float) amount * 28f, 0f, max());
        lastActivity = System.currentTimeMillis();
    }

    public void reset() {
        target = 0f;
        offset.set(0f);
    }

    /** Scrolls so that the span [top, bottom] (content coordinates) is visible. */
    public void reveal(float top, float bottom) {
        if (top < target) target = top;
        else if (bottom > target + view) target = bottom - view;
        target = MathUtil.clamp(target, 0f, max());
    }

    public float update(float dt) {
        return offset.update(MathUtil.clamp(target, 0f, max()), dt);
    }

    public void renderBar(DrawContext ctx, Theme t, float x, float y, float h, boolean hovered, float dt) {
        barX = x;
        barY = y;
        barH = h;
        boolean active = hovered || dragging || System.currentTimeMillis() - lastActivity < 900;
        float a = barAlpha.update(max() > 0.5f && active ? 1f : 0f, dt);
        if (a <= 0.01f || max() <= 0.5f) return;
        float thumbH = Math.max(18f, h * view / content);
        float ty = y + (h - thumbH) * (offset.get() / max());
        Render2D.round(ctx, x, ty, 2.5f, thumbH, 1.25f, ColorUtil.withAlpha(t.text, (dragging ? 0.45f : 0.22f) * a));
    }

    public boolean mouseClicked(double mx, double my) {
        if (max() <= 0.5f || barAlpha.get() < 0.3f) return false;
        if (mx >= barX - 3 && mx <= barX + 6 && my >= barY && my <= barY + barH) {
            dragging = true;
            dragStartY = (float) my;
            dragStartTarget = target;
            return true;
        }
        return false;
    }

    public boolean mouseDragged(double my) {
        if (!dragging) return false;
        float thumbH = Math.max(18f, barH * view / content);
        float track = Math.max(1f, barH - thumbH);
        target = MathUtil.clamp(dragStartTarget + ((float) my - dragStartY) / track * max(), 0f, max());
        offset.set(target);
        lastActivity = System.currentTimeMillis();
        return true;
    }

    public boolean mouseReleased() {
        boolean was = dragging;
        dragging = false;
        return was;
    }

    public boolean isDragging() { return dragging; }
}
