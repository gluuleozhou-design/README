package dev.wraith.gui.setting;

import dev.wraith.gui.UiSounds;
import dev.wraith.gui.widget.ToggleSwitch;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import net.minecraft.client.gui.DrawContext;

public final class BooleanRow extends SettingRow {
    private final BooleanSetting b;
    private final ToggleSwitch sw = new ToggleSwitch();

    BooleanRow(BooleanSetting b) {
        super(b);
        this.b = b;
    }

    @Override
    public float fullHeight() { return 18f; }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float cy = y + h / 2f;
        drawLabel(ctx, t, mx, my, cy, dt);
        sw.render(ctx, t, x + w - 20f, cy - 5.5f, 20f, 11f, b.get(), hovered(mx, my), dt);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !hovered(mx, my)) return false;
        b.toggle();
        UiSounds.toggle(b.get());
        return true;
    }
}
