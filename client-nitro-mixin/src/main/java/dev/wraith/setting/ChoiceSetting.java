package dev.wraith.setting;

import java.util.List;

/** Shared view of {@link ModeSetting} and {@link EnumSetting} so both use one dropdown control. */
public interface ChoiceSetting {
    List<String> getOptions();

    int getIndex();

    void setIndex(int index);

    default void cycle(int direction) {
        int n = getOptions().size();
        if (n == 0) return;
        setIndex(Math.floorMod(getIndex() + direction, n));
    }
}
