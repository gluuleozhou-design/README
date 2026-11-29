package dev.wraith.gui.page;

import dev.wraith.gui.widget.Widget;

/** A piece of a scrolling settings tab: measures its own height for a given width. */
abstract class Block extends Widget {
    abstract float measure(float width, float dt);

    boolean charTypedBlock(char c, int modifiers) { return charTyped(c, modifiers); }
}
