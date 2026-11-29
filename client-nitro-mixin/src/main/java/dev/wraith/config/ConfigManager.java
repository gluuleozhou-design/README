package dev.wraith.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.wraith.WraithClient;
import dev.wraith.keybind.Keybind;
import dev.wraith.util.Log;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * Named configs in {@code .minecraft/wraith/configs/}. Changes are saved automatically a few
 * seconds after the last edit, when menus close and when the game quits. Files are written
 * atomically, and an unreadable file is set aside instead of being overwritten.
 */
public final class ConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long AUTOSAVE_DELAY_MS = 3000L;
    private static ConfigManager instance;

    private final WraithClient wraith;
    private final Path root;
    private final Path configs;
    private final Path clientFile;
    private String active = "default";
    private boolean dirty;
    private long dirtySince;
    private boolean loading;
    private final Map<String, Keybind> binds = new HashMap<>();
    private String previous;
    private final java.util.LinkedHashSet<String> favorites = new java.util.LinkedHashSet<>();

    public boolean isFavorite(String module) { return favorites.contains(module); }

    public java.util.Set<String> favorites() { return java.util.Collections.unmodifiableSet(favorites); }

    /** Pin or unpin a module in the Favourites list. */
    public void toggleFavorite(String module) {
        if (!favorites.remove(module)) favorites.add(module);
        writeClientFile();
    }

    public ConfigManager(WraithClient wraith) {
        this.wraith = wraith;
        this.root = FabricLoader.getInstance().getGameDir().resolve("wraith");
        this.configs = root.resolve("configs");
        this.clientFile = root.resolve("client.json");
        instance = this;
        // Any setting change (module settings, GUI settings, HUD) schedules a save. This hook was
        // never connected before, so setting edits only got saved when a toggle happened to.
        dev.wraith.setting.Setting.setChangeHook(() -> {
            if (!loading) markDirty();
        });
        try {
            Files.createDirectories(configs);
        } catch (IOException e) {
            Log.error("Could not create " + configs, e);
        }
        Log.info("ConfigManager initialized ({})", configs);
    }

    public static void markDirtyStatic() {
        if (instance != null) instance.markDirty();
    }

    public void markDirty() {
        if (loading) return;
        if (!dirty) dirtySince = System.currentTimeMillis();
        dirty = true;
    }

    /** Called every client tick: saves once edits have settled. */
    public void tick() {
        if (dirty && System.currentTimeMillis() - dirtySince >= AUTOSAVE_DELAY_MS) save();
    }

    public void saveIfDirty() {
        if (dirty) save();
    }

    public String active() { return active; }

    public Path folder() { return configs; }

    /** Loads the last active config, or creates default.json on first start. */
    public void loadStartup() {
        try {
            if (Files.exists(clientFile)) {
                JsonObject o = JsonParser.parseString(Files.readString(clientFile, StandardCharsets.UTF_8)).getAsJsonObject();
                if (o.has("active")) active = sanitize(o.get("active").getAsString());
                if (o.has("previous")) previous = sanitize(o.get("previous").getAsString());
                if (o.has("favorites") && o.get("favorites").isJsonArray()) {
                    for (JsonElement f : o.getAsJsonArray("favorites")) favorites.add(f.getAsString());
                }
                if (o.has("binds") && o.get("binds").isJsonObject()) {
                    JsonObject b = o.getAsJsonObject("binds");
                    for (String k : b.keySet()) {
                        Keybind kb = Keybind.parse(b.get(k).getAsString());
                        if (!kb.isNone()) binds.put(sanitize(k), kb);
                    }
                }
            }
        } catch (Exception e) {
            Log.warn("client.json was unreadable, starting with the default config");
        }
        if (active.isEmpty() || !Files.exists(file(active))) active = "default";
        if (Files.exists(file(active))) load(active, false);
        else save();
    }

    public List<String> list() {
        List<String> names = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(configs, "*.json")) {
            for (Path p : ds) {
                String n = p.getFileName().toString();
                names.add(n.substring(0, n.length() - 5));
            }
        } catch (IOException e) {
            Log.error("Could not list configs", e);
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        if (!names.contains(active)) names.add(0, active);
        return names;
    }

    private Path file(String name) { return configs.resolve(name + ".json"); }

    /** Keeps names file-system safe: letters, digits, dash and underscore, 24 characters max. */
    public static String sanitize(String name) {
        StringBuilder b = new StringBuilder();
        for (char c : name.trim().replace(' ', '_').toCharArray()) {
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-') b.append(c);
            if (b.length() >= 24) break;
        }
        return b.toString();
    }

    public boolean exists(String name) { return Files.exists(file(sanitize(name))); }

    public boolean save() { return saveAs(active); }

    public boolean saveAs(String name) {
        String n = sanitize(name);
        if (n.isEmpty()) return false;
        try {
            JsonObject json = ConfigSerializer.write(wraith);
            writeAtomic(file(n), GSON.toJson(json));
            dirty = false;
            if (!n.equals(active)) {
                active = n;
                writeClientFile();
            }
            return true;
        } catch (Exception e) {
            Log.error("Could not save config " + n, e);
            if (wraith.notifications() != null) wraith.notifications().error("Config not saved", "Couldn't write " + n + ".json");
            return false;
        }
    }

    /** Creates a new config from the current state and switches to it. */
    public boolean create(String name) {
        String n = sanitize(name);
        if (n.isEmpty() || exists(n)) return false;
        boolean ok = saveAs(n);
        if (ok) wraith.notifications().success("Config created", n);
        return ok;
    }

    public boolean load(String name) { return load(name, true); }

    private boolean load(String name, boolean notify) {
        String n = sanitize(name);
        Path p = file(n);
        if (!Files.exists(p)) return false;
        if (notify && dirty) save();
        try {
            JsonElement e = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8));
            if (!e.isJsonObject()) throw new IllegalStateException("not a JSON object");
            loading = true;
            try {
                ConfigSerializer.read(wraith, e.getAsJsonObject());
            } finally {
                loading = false;
            }
            active = n;
            dirty = false;
            // Written by an older Wraith: save it in the new format straight away, so modules that
            // were reset by an update aren't reset again on every launch.
            if (ConfigSerializer.lastReadVersion < ConfigSerializer.VERSION) markDirty();
            writeClientFile();
            Log.info("Loaded config {}", n);
            if (notify) wraith.notifications().success("Config loaded", n);
            return true;
        } catch (Exception ex) {
            Log.error("Config " + n + " is corrupt; it was set aside", ex);
            quarantine(p);
            if (wraith.notifications() != null) wraith.notifications().error("Config was unreadable", n + " was renamed and a fresh one saved");
            active = n;
            save();
            return false;
        }
    }

    public boolean delete(String name) {
        String n = sanitize(name);
        try {
            if (!Files.deleteIfExists(file(n))) return false;
            if (binds.remove(n) != null || n.equals(previous)) {
                if (n.equals(previous)) previous = null;
                writeClientFile();
            }
            if (n.equals(active)) {
                List<String> rest = list();
                rest.remove(n);
                if (rest.isEmpty()) {
                    active = "default";
                    save();
                } else {
                    load(rest.get(0), false);
                }
            }
            wraith.notifications().info("Config deleted", n);
            return true;
        } catch (IOException e) {
            Log.error("Could not delete config " + n, e);
            return false;
        }
    }

    public boolean rename(String from, String to) {
        String a = sanitize(from), b = sanitize(to);
        if (a.isEmpty() || b.isEmpty() || a.equals(b) || exists(b)) return false;
        try {
            Files.move(file(a), file(b));
            if (a.equals(active)) active = b;
            Keybind kb = binds.remove(a);
            if (kb != null) binds.put(b, kb);
            if (a.equals(previous)) previous = b;
            writeClientFile();
            wraith.notifications().info("Config renamed", a + " to " + b);
            return true;
        } catch (IOException e) {
            Log.error("Could not rename config " + a, e);
            return false;
        }
    }

    // ------------------------------------------------------------------ hotkeys

    public Keybind bindOf(String name) { return binds.getOrDefault(sanitize(name), Keybind.NONE); }

    public void setBind(String name, Keybind kb) {
        String n = sanitize(name);
        if (kb == null || kb.isNone()) binds.remove(n);
        else {
            binds.values().remove(kb); // one config per key
            binds.put(n, kb);
        }
        writeClientFile();
    }

    /**
     * Hotkey for a config: switches to it, or, if it's already the active one, switches back to
     * whatever you were using before (so the same key toggles it off).
     */
    public void toggleProfile(String name) {
        String n = sanitize(name);
        if (!exists(n)) return;
        if (n.equals(active)) {
            if (previous != null && !previous.equals(n) && exists(previous)) {
                String back = previous;
                previous = null;
                load(back);
            }
            return;
        }
        previous = active;
        load(n);
    }

    /** @return true if a config hotkey matched (in game). */
    public boolean onKey(int key) {
        for (Map.Entry<String, Keybind> e : new HashMap<>(binds).entrySet()) {
            if (e.getValue().matchesKey(key)) {
                toggleProfile(e.getKey());
                return true;
            }
        }
        return false;
    }

    public void onMouse(int button) {
        for (Map.Entry<String, Keybind> e : new HashMap<>(binds).entrySet()) {
            if (e.getValue().matchesMouse(button)) {
                toggleProfile(e.getKey());
                return;
            }
        }
    }

    /**
     * Writes ready-made configs for each game mode from your current setup: the same settings,
     * with only that mode's combat modules switched on. Existing configs are left alone.
     */
    /** True if {@code name} is a game-mode preset Wraith wrote (not a config you made). */
    private boolean isWraithPreset(String name) {
        try {
            JsonElement e = JsonParser.parseString(Files.readString(file(sanitize(name)), StandardCharsets.UTF_8));
            if (!e.isJsonObject()) return false;
            JsonObject o = e.getAsJsonObject();
            if (o.has("preset")) return o.get("preset").getAsBoolean();
            // presets from before they were marked: same name, older file
            return o.has("version") && o.get("version").getAsInt() < 14;
        } catch (Exception ex) {
            return false;
        }
    }

    public int createPresets() {
        int made = 0;
        int refreshed = 0;
        if (dirty) save(); // the presets are built from your current setup: make sure it's saved first
        for (Map.Entry<String, List<String>> e : ConfigSerializer.PRESETS.entrySet()) {
            if (exists(e.getKey())) {
                if (!isWraithPreset(e.getKey())) continue; // a config of yours with that name: leave it alone
                refreshed++;
            }
            try {
                JsonObject json = ConfigSerializer.preset(wraith, e.getKey(), e.getValue());
                writeAtomic(file(e.getKey()), GSON.toJson(json));
                made++;
            } catch (Exception ex) {
                Log.error("Could not write preset " + e.getKey(), ex);
            }
        }
        int fresh = made - refreshed;
        if (made == 0) wraith.notifications().info("Presets", "Couldn't write the game-mode configs");
        else if (fresh > 0) wraith.notifications().success("Presets created", made + " game-mode configs from your setup. Give them hotkeys in Configs.");
        else wraith.notifications().success("Presets updated", "Refreshed from your current setup and the newest modules");
        return made;
    }

    public void openFolder() {
        try {
            Files.createDirectories(configs);
            Util.getOperatingSystem().open(configs);
        } catch (Exception e) {
            Log.error("Could not open the config folder", e);
        }
    }

    private void writeClientFile() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("active", active);
            if (previous != null) o.addProperty("previous", previous);
            JsonObject b = new JsonObject();
            for (Map.Entry<String, Keybind> e : binds.entrySet()) b.addProperty(e.getKey(), e.getValue().serialize());
            o.add("binds", b);
            com.google.gson.JsonArray fav = new com.google.gson.JsonArray();
            for (String f : favorites) fav.add(f);
            o.add("favorites", fav);
            writeAtomic(clientFile, GSON.toJson(o));
        } catch (IOException e) {
            Log.error("Could not write client.json", e);
        }
    }

    private static void writeAtomic(Path target, String content) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void quarantine(Path p) {
        try {
            String stamp = Long.toString(System.currentTimeMillis(), 36).toLowerCase(Locale.ROOT);
            Files.move(p, p.resolveSibling(p.getFileName() + ".corrupt-" + stamp), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
    }
}
