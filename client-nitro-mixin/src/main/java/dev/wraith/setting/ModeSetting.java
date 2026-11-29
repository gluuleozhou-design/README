package dev.wraith.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.List;

public class ModeSetting extends Setting<String> implements ChoiceSetting {
    private final List<String> modes;

    public ModeSetting(String name, String description, String defaultValue, String... modes) {
        super(name, description, defaultValue);
        this.modes = List.of(modes);
    }

    @Override
    protected String sanitize(String v) {
        if (v == null) return null;
        for (String m : modes) if (m.equalsIgnoreCase(v)) return m;
        return null;
    }

    public boolean is(String mode) { return value.equalsIgnoreCase(mode); }

    @Override
    public List<String> getOptions() { return modes; }

    @Override
    public int getIndex() { return Math.max(0, modes.indexOf(value)); }

    @Override
    public void setIndex(int index) { if (index >= 0 && index < modes.size()) set(modes.get(index)); }

    @Override
    public JsonElement toJson() { return new JsonPrimitive(value); }

    @Override
    public void fromJson(JsonElement e) {
        if (e != null && e.isJsonPrimitive()) set(e.getAsString());
    }
}
