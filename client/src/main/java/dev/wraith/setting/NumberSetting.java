package dev.wraith.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.Locale;

public class NumberSetting extends Setting<Double> {
    private final double min;
    private final double max;
    private final double step;
    private String suffix = "";

    public NumberSetting(String name, String description, double defaultValue, double min, double max, double step) {
        super(name, description, defaultValue);
        this.min = min;
        this.max = max;
        this.step = step;
    }

    public NumberSetting suffix(String suffix) {
        this.suffix = suffix;
        return this;
    }

    @Override
    protected Double sanitize(Double v) {
        if (v == null || v.isNaN()) return null;
        double c = Math.max(min, Math.min(max, v));
        if (step > 0) c = min + Math.round((c - min) / step) * step;
        c = Math.max(min, Math.min(max, c));
        return Math.round(c * 1_000_000d) / 1_000_000d;
    }

    public double getMin() { return min; }

    public double getMax() { return max; }

    public double getStep() { return step; }

    public float getFloat() { return value.floatValue(); }

    public int getInt() { return (int) Math.round(value); }

    /** The value as the active model plays it (see {@link dev.wraith.model.Tuning}); combat logic reads this. */
    public float tuned() { return (float) dev.wraith.model.Tuning.apply(this, value); }

    public double tunedD() { return dev.wraith.model.Tuning.apply(this, value); }

    public int tunedInt() { return (int) Math.round(dev.wraith.model.Tuning.apply(this, value)); }

    public float fraction() { return max <= min ? 0f : (float) ((value - min) / (max - min)); }

    public void setFraction(double f) { set(min + (max - min) * Math.max(0, Math.min(1, f))); }

    public String format() {
        int decimals = step >= 1 ? 0 : step >= 0.1 ? 1 : 2;
        return String.format(Locale.ROOT, "%." + decimals + "f", value) + suffix;
    }

    @Override
    public JsonElement toJson() { return new JsonPrimitive(value); }

    @Override
    public void fromJson(JsonElement e) {
        if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) set(e.getAsDouble());
    }
}
