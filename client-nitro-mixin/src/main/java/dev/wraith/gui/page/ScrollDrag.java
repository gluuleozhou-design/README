package dev.wraith.gui.page;

import dev.wraith.gui.widget.Scroller;
import dev.wraith.gui.widget.Widget;
import net.minecraft.client.gui.DrawContext;

/** Adapts a scrollbar drag to the screen's drag routing. */
final class ScrollDrag extends Widget {
    private final Scroller scroller;

    ScrollDrag(Scroller scroller) { this.scroller = scroller; }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {}

    @Override
    public boolean mouseDragged(double mx, double my, int button) { return scroller.mouseDragged(my); }

    @Override
    public boolean mouseReleased(double mx, double my, int button) { return scroller.mouseReleased(); }
}
