package dev.wraith.module;

import dev.wraith.setting.KeybindSetting;

/**
 * A module that, while enabled, runs an action when its trigger key is pressed (its normal
 * keybind still turns it on and off).
 */
public interface Triggerable {
    KeybindSetting triggerKey();

    void trigger();
}
