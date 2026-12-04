package dev.wraith.module.impl.client;

import dev.wraith.module.Category;
import dev.wraith.render.Icon;
import dev.wraith.module.Module;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;

public final class NotificationsModule extends Module implements dev.wraith.module.Triggerable {
    public final NumberSetting duration = add(new NumberSetting("Duration", "How long each toast stays", 2.5, 1, 8, 0.5).suffix(" s"));
    public final NumberSetting maxVisible = add(new NumberSetting("Max visible", "Toasts shown at once", 4, 1, 8, 1));
    public final BooleanSetting onToggle = add(new BooleanSetting("Module toggles", "Notify when a module is switched", true));
    public final BooleanSetting silenceAll = add(new BooleanSetting("Silence all", "No Wraith notifications at all (errors are still written to the log)", false));
    public final dev.wraith.setting.KeybindSetting muteKey = add(new dev.wraith.setting.KeybindSetting("Mute key", "Press to silence or un-silence every Wraith notification", dev.wraith.keybind.Keybind.NONE));
    public final ModeSetting position = add(new ModeSetting("Position", "Screen corner for toasts", "Bottom right", "Bottom right", "Top right"));
    public final BooleanSetting stackRepeats = nitro(new BooleanSetting("Stack repeats",
            "The same message again while it's still showing counts up (x2, x3) on that toast instead of a new one, quietly", true));

    public NotificationsModule() {
        super("Notifications", "Toasts for toggles, configs and errors", Category.CLIENT);
        icon(Icon.BELL);
        storeEnabled(true);
    }

    @Override
    protected boolean showsInArrayListOption() { return false; }

    @Override
    public dev.wraith.setting.KeybindSetting triggerKey() { return muteKey; }

    @Override
    public void trigger() {
        silenceAll.set(!silenceAll.get());
        if (!silenceAll.get()) dev.wraith.WraithClient.get().notifications().info("Notifications", "On again");
    }
}
