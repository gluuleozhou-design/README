package dev.wraith.gui.widget;

import dev.wraith.util.MathUtil;
import net.minecraft.client.gui.DrawContext;

/**
 * Base for interactive pieces of the interface. Layout is done by the parent each frame via
 * {@link #setBounds}; input handlers receive coordinates in the same space.
 */
public abstract class Widget {
    public float x, y, w, h;

    public void setBounds(float x, float y, float w, float h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    public abstract void render(DrawContext ctx, float mx, float my, float dt);

    public boolean hovered(double mx, double my) { return MathUtil.inside(mx, my, x, y, w, h); }

    public boolean mouseClicked(double mx, double my, int button) { return false; }

    public boolean mouseReleased(double mx, double my, int button) { return false; }

    public boolean mouseDragged(double mx, double my, int button) { return false; }

    public boolean mouseScrolled(double mx, double my, double amount) { return false; }

    public boolean keyPressed(int key, int scancode, int modifiers) { return false; }

    public boolean charTyped(char c, int modifiers) { return false; }

    /** Called when keyboard focus moves elsewhere. */
    public void onFocusLost() {}
}
