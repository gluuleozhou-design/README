package dev.wraith.setting;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** A list of any blocks in the game, stored by id (e.g. minecraft:diamond_ore). */
public class BlockListSetting extends Setting<List<String>> {
    private Set<Block> resolved = Collections.emptySet();
    private List<String> resolvedFor;

    public BlockListSetting(String name, String description, String... defaults) {
        super(name, description, List.of(defaults));
    }

    @Override
    protected List<String> sanitize(List<String> v) {
        if (v == null) return null;
        LinkedHashSet<String> clean = new LinkedHashSet<>();
        for (String s : v) {
            Identifier id = Identifier.tryParse(s.trim().toLowerCase());
            if (id != null && Registries.BLOCK.containsId(id)) clean.add(id.toString());
        }
        return List.copyOf(clean);
    }

    public void add(String id) {
        List<String> n = new ArrayList<>(get());
        n.add(id);
        set(n);
    }

    public void remove(String id) {
        List<String> n = new ArrayList<>(get());
        n.remove(id);
        set(n);
    }

    public boolean contains(String id) { return get().contains(id); }

    /** The blocks themselves (cached until the list changes). */
    public Set<Block> blocks() {
        List<String> cur = get();
        if (cur != resolvedFor) {
            Set<Block> out = new HashSet<>();
            for (String s : cur) {
                Identifier id = Identifier.tryParse(s);
                if (id == null) continue;
                Block b = Registries.BLOCK.get(id);
                if (b != null && b != Blocks.AIR) out.add(b);
            }
            resolved = out;
            resolvedFor = cur;
        }
        return resolved;
    }

    @Override
    public JsonElement toJson() {
        JsonArray a = new JsonArray();
        for (String s : get()) a.add(s);
        return a;
    }

    @Override
    public void fromJson(JsonElement e) {
        if (e == null || !e.isJsonArray()) return;
        List<String> out = new ArrayList<>();
        for (JsonElement x : e.getAsJsonArray()) if (x.isJsonPrimitive()) out.add(x.getAsString());
        set(out);
    }
}
