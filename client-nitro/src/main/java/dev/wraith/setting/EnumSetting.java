package dev.wraith.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class EnumSetting<E extends Enum<E>> extends Setting<E> implements ChoiceSetting {
    private final E[] constants;
    private final List<String> names;

    public EnumSetting(String name, String description, E defaultValue) {
        super(name, description, defaultValue);
        this.constants = defaultValue.getDeclaringClass().getEnumConstants();
        List<String> n = new ArrayList<>(constants.length);
        for (E c : constants) n.add(pretty(c));
        this.names = Collections.unmodifiableList(n);
    }

    private static String pretty(Enum<?> e) {
        String s = e.toString();
        if (!s.equals(e.name())) return s;
        String[] parts = e.name().toLowerCase().split("_");
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return b.toString();
    }

    @Override
    public List<String> getOptions() { return names; }

    @Override
    public int getIndex() { return value.ordinal(); }

    @Override
    public void setIndex(int index) { if (index >= 0 && index < constants.length) set(constants[index]); }

    @Override
    public JsonElement toJson() { return new JsonPrimitive(value.name()); }

    @Override
    public void fromJson(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) return;
        String s = e.getAsString();
        for (E c : constants) if (c.name().equalsIgnoreCase(s)) set(c);
    }
}
