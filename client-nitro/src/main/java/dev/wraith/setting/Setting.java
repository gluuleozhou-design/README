package dev.wraith.setting;

import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Base class for every configurable value. The GUI picks a control from the concrete type,
 * and the config system serialises it by name.
 */
public abstract class Setting<T> {
    private static Runnable changeHook = () -> {};

    private final String name;
    private final String description;
    private final T defaultValue;
    protected T value;
    private BooleanSupplier visibility = () -> true;
    private final List<Consumer<T>> listeners = new ArrayList<>(1);
    /** The module (or settings page) this belongs to, for model tuning. */
    private String owner = "";

    protected Setting(String name, String description, T defaultValue) {
        this.name = name;
        this.description = description;
        this.defaultValue = defaultValue;
        this.value = defaultValue;
    }

    /** Called after any setting changes (the config system uses it for autosave). */
    public static void setChangeHook(Runnable hook) { changeHook = hook == null ? () -> {} : hook; }

    public String getName() { return name; }

    public String owner() { return owner; }

    public void setOwner(String owner) { this.owner = owner == null ? "" : owner; }

    public String getDescription() { return description; }

    public T get() { return value; }

    public T getDefault() { return defaultValue; }

    public void set(T newValue) {
        T sanitized = sanitize(newValue);
        if (sanitized == null || sanitized.equals(value)) return;
        value = sanitized;
        for (Consumer<T> l : listeners) {
            try {
                l.accept(sanitized);
            } catch (RuntimeException e) {
                dev.wraith.util.Log.error("Setting listener failed for " + name, e);
            }
        }
        changeHook.run();
    }

    /** @return the value to store, or null to reject it. */
    protected T sanitize(T v) { return v; }

    public void reset() { set(defaultValue); }

    public boolean isVisible() { return visibility.getAsBoolean(); }

    private boolean nitro;

    /** New or rebuilt in Wraith Nitro: the menu marks it with a small flame. */
    public boolean isNitro() { return nitro; }

    public void markNitro() { nitro = true; }

    @SuppressWarnings("unchecked")
    public <S extends Setting<T>> S visibleWhen(BooleanSupplier condition) {
        this.visibility = condition;
        return (S) this;
    }

    @SuppressWarnings("unchecked")
    public <S extends Setting<T>> S onChange(Consumer<T> listener) {
        listeners.add(listener);
        return (S) this;
    }

    public abstract JsonElement toJson();

    public abstract void fromJson(JsonElement element);
}
