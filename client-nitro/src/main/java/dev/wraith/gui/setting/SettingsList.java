package dev.wraith.gui.setting;

import dev.wraith.gui.widget.Widget;
import dev.wraith.render.Render2D;
import dev.wraith.setting.Setting;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Vertical stack of setting rows. Rows whose visibility condition turns false collapse
 * smoothly instead of popping out.
 */
public final class SettingsList extends Widget {
    private static final float GAP = 2f;
    private final List<SettingRow> rows = new ArrayList<>();

    public SettingsList(List<? extends Setting<?>> settings) {
        for (Setting<?> s : settings) rows.add(SettingRow.create(s));
    }

    public SettingsList add(SettingRow row) {
        rows.add(row);
        return this;
    }

    public List<SettingRow> rows() { return rows; }

    /** Height for the current frame, advancing visibility animations. */
    public float measure(float dt) {
        float total = 0f;
        for (SettingRow r : rows) {
            float v = r.updateVisibility(dt);
            if (v <= 0.001f) continue;
            total += (r.fullHeight() + GAP) * v;
        }
        return Math.max(0f, total - GAP);
    }

    /** Lays rows out from (x, y) and draws them. Call {@link #measure} first in the frame. */
    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        float cy = y;
        for (SettingRow r : rows) {
            float v = r.visibility();
            if (v <= 0.001f) {
                r.setBounds(x, -10000f, w, 0f);
                continue;
            }
            float fh = r.fullHeight();
            r.setBounds(x, cy, w, fh);
            Render2D.pushAlpha(v * v);
            r.render(ctx, r.interactive() ? mx : -1e6f, r.interactive() ? my : -1e6f, dt);
            Render2D.popAlpha();
            cy += (fh + GAP) * v;
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        for (SettingRow r : rows) if (r.interactive() && r.mouseClicked(mx, my, button)) return true;
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scancode, int modifiers) {
        for (SettingRow r : rows) if (r.keyPressed(key, scancode, modifiers)) return true;
        return false;
    }
}
