package dev.wraith.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import dev.wraith.util.ColorUtil;

public class ColorSetting extends Setting<Integer> {
    private final boolean allowAlpha;

    public ColorSetting(String name, String description, int defaultArgb, boolean allowAlpha) {
        super(name, description, defaultArgb);
        this.allowAlpha = allowAlpha;
    }

    public ColorSetting(String name, String description, int defaultArgb) {
        this(name, description, defaultArgb, true);
    }

    @Override
    protected Integer sanitize(Integer v) {
        if (v == null) return null;
        return allowAlpha ? v : (v | 0xFF000000);
    }

    public boolean allowsAlpha() { return allowAlpha; }

    public int getColor() { return value; }

    @Override
    public JsonElement toJson() { return new JsonPrimitive(ColorUtil.toHex(value, true)); }

    @Override
    public void fromJson(JsonElement e) {
        if (e != null && e.isJsonPrimitive()) set(ColorUtil.parseHex(e.getAsString(), getDefault()));
    }
}
