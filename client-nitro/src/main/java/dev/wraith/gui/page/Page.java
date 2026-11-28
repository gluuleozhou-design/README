package dev.wraith.gui.page;

import net.minecraft.client.gui.DrawContext;

/** A view shown in the ClickGUI's content area. Coordinates are in interface units. */
public interface Page {
    String title();

    String subtitle();

    /** Called when the page becomes visible. */
    default void onShow() {}

    void render(DrawContext ctx, float x, float y, float w, float h, float mx, float my, float dt);

    default boolean mouseClicked(double mx, double my, int button) { return false; }

    default boolean mouseScrolled(double mx, double my, double amount) { return false; }

    default boolean keyPressed(int key, int scancode, int modifiers) { return false; }

    default boolean charTyped(char c, int modifiers) { return false; }
}
