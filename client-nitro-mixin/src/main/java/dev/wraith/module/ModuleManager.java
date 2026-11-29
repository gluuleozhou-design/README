package dev.wraith.module;

import dev.wraith.hud.HudManager;
import dev.wraith.module.impl.client.ArrayListModule;
import dev.wraith.module.impl.client.ClickGuiModule;
import dev.wraith.module.impl.client.Diagnostics;
import dev.wraith.module.impl.client.WraithTag;
import dev.wraith.module.impl.client.HudModule;
import dev.wraith.module.impl.client.NotificationsModule;
import dev.wraith.module.impl.client.WatermarkModule;
import dev.wraith.module.impl.combat.CrystalMacro;
import dev.wraith.module.impl.combat.CrystalBot;
import dev.wraith.module.impl.combat.CrystalOptimizer;
import dev.wraith.module.impl.combat.PopCounter;
import dev.wraith.module.impl.combat.AutoPearlCrystal;
import dev.wraith.module.impl.combat.AnchorMacro;
import dev.wraith.module.impl.combat.AutoTotem;
import dev.wraith.module.impl.combat.HoverTotem;
import dev.wraith.module.impl.combat.ShieldStun;
import dev.wraith.module.impl.combat.AutoWeb;
import dev.wraith.module.impl.combat.AutoHealthPot;
import dev.wraith.module.impl.combat.AutoRetreat;
import dev.wraith.module.impl.combat.AntiWeb;
import dev.wraith.module.impl.combat.PotRefill;
import dev.wraith.module.impl.combat.AutoGapple;
import dev.wraith.module.impl.combat.WaterClutch;
import dev.wraith.module.impl.combat.KillAura;
import dev.wraith.module.impl.combat.Reach;
import dev.wraith.module.impl.combat.SafeAnchor;
import dev.wraith.module.impl.combat.TriggerBot;
import dev.wraith.module.impl.combat.SwordBot;
import dev.wraith.module.impl.combat.AutoCrit;
import dev.wraith.module.impl.combat.ComboTap;
import dev.wraith.module.impl.combat.JumpReset;
import dev.wraith.module.impl.mace.AutoMace;
import dev.wraith.module.impl.mace.AttributeSwap;
import dev.wraith.module.impl.mace.PearlCatch;
import dev.wraith.module.impl.mace.StunSlam;
import dev.wraith.module.impl.movement.SafeWalk;
import dev.wraith.module.impl.movement.Flight;
import dev.wraith.module.impl.movement.Sprint;
import dev.wraith.module.impl.player.AutoEat;
import dev.wraith.module.impl.player.AutoTool;
import dev.wraith.module.impl.render.ESP;
import dev.wraith.module.impl.render.BlockESP;
import dev.wraith.module.impl.render.BlockHighlight;
import dev.wraith.module.impl.render.Fullbright;
import dev.wraith.module.impl.render.Tracers;
import dev.wraith.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Registry of every module. Register new modules in the constructor. */
public final class ModuleManager {
    private final List<Module> modules = new ArrayList<>();
    private final Map<Class<? extends Module>, Module> byClass = new HashMap<>();
    private final Map<Category, List<Module>> byCategory = new EnumMap<>(Category.class);

    public ModuleManager(HudManager hud) {
        // Combat
        register(new dev.wraith.module.impl.combat.AutoAirPlace()); // before Crystal Bot: it sees Air Place busy the tick it starts
        register(new CrystalBot());
        register(new AnchorMacro());
        register(new SafeAnchor());
        register(new AutoPearlCrystal());
        register(new CrystalMacro());
        register(new CrystalOptimizer());
        register(new PopCounter());
        register(new AutoTotem());
        register(new dev.wraith.module.impl.cart.AutoInstaCart());
        register(new dev.wraith.module.impl.cart.AutoXbow());
        register(new HoverTotem());
        register(new TriggerBot());
        register(new SwordBot());
        register(new dev.wraith.module.impl.combat.AutoClicker());
        register(new AutoCrit());
        register(new ComboTap());
        register(new JumpReset());
        register(new ShieldStun());
        register(new AutoWeb());
        register(new AutoHealthPot());
        register(new AutoRetreat());
        register(new AntiWeb());
        register(new PotRefill());
        register(new AutoGapple());
        register(new WaterClutch());
        register(new KillAura());
        register(new Reach());
        // Combat: mace
        register(new AutoMace());
        register(new StunSlam());
        register(new AttributeSwap());
        register(new PearlCatch());
        // Player
        register(new AutoEat());
        register(new AutoTool());
        // Movement
        register(new Sprint());
        register(new SafeWalk());
        register(new dev.wraith.module.impl.movement.AutoGodBridge());
        register(new Flight());
        // Render
        register(new ESP());
        register(new Fullbright());
        register(new Tracers());
        register(new BlockESP());
        register(new dev.wraith.module.impl.render.BaseFinder());
        register(new dev.wraith.module.impl.render.Freelook());
        register(new dev.wraith.module.impl.render.BlockTracker());
        register(new BlockHighlight());
        // Client
        register(new ClickGuiModule());
        register(new HudModule());
        register(new ArrayListModule(hud.arrayList));
        register(new WatermarkModule(hud.watermark));
        register(new NotificationsModule());
        register(new Diagnostics());
        register(new WraithTag());

        for (Category c : Category.values()) byCategory.computeIfAbsent(c, k -> new ArrayList<>());
        Log.info("ModuleManager initialized ({} modules)", modules.size());
    }

    private void register(Module m) {
        m.captureDefaults();
        modules.add(m);
        byClass.put(m.getClass(), m);
        byCategory.computeIfAbsent(m.getCategory(), k -> new ArrayList<>()).add(m);
    }

    public List<Module> getModules() { return Collections.unmodifiableList(modules); }

    public List<Module> getModules(Category c) { return Collections.unmodifiableList(byCategory.get(c)); }

    @SuppressWarnings("unchecked")
    public <M extends Module> M get(Class<M> type) { return (M) byClass.get(type); }

    public Module find(String name) {
        for (Module m : modules) if (m.getName().equalsIgnoreCase(name)) return m;
        return null;
    }

    public List<Module> getModules(Category c, Section s) {
        if (s == null) return getModules(c);
        List<Module> out = new ArrayList<>();
        for (Module m : byCategory.get(c)) if (m.inSection(s)) out.add(m);
        return out;
    }

    public int enabledCount(Section s) {
        int n = 0;
        for (Module m : modules) if (m.inSection(s) && m.isToggleable() && m.isEnabled()) n++;
        return n;
    }

    public int enabledCount(Category c) {
        int n = 0;
        for (Module m : byCategory.get(c)) if (m.isToggleable() && m.isEnabled()) n++;
        return n;
    }

    private final java.util.Map<Module, Long> lastErrorLog = new java.util.HashMap<>();

    /**
     * Runs one module's hook. If it throws, only that module skips this tick: every other module
     * still runs. (Before, one module failing on some odd server state made all the modules after
     * it in the list silently stop until that state went away.)
     */
    private void safely(Module m, Runnable r, String what) {
        try {
            r.run();
        } catch (Throwable t) {
            long now = System.currentTimeMillis();
            Long last = lastErrorLog.get(m);
            if (last == null || now - last > 10000) {
                lastErrorLog.put(m, now);
                Log.error(what + " failed in " + m.getName(), t);
            }
        }
    }

    public void tick() {
        for (Module m : modules) if (m.isToggleable() && m.isEnabled()) safely(m, m::tick, "Tick");
    }

    public void worldChanged() {
        for (Module m : modules) {
            try {
                m.onWorldChange();
            } catch (RuntimeException e) {
                Log.error("World change handling failed in " + m.getName(), e);
            }
        }
    }

    public void preTick() {
        for (Module m : modules) if (m.isToggleable() && m.isEnabled()) safely(m, m::preTick, "Pre-tick");
    }

    public void frame(float dt) {
        for (Module m : modules) if (m.isToggleable() && m.isEnabled()) safely(m, () -> m.frame(dt), "Frame");
    }

    /**
     * Searches names, categories and descriptions. Every word of the query must match
     * somewhere; results are ranked name prefix &gt; word prefix &gt; name &gt; category &gt; description.
     */
    public List<Module> search(String query) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return List.of();
        String[] tokens = q.split("\\s+");
        List<Module> hits = new ArrayList<>();
        Map<Module, Integer> scores = new HashMap<>();
        for (Module m : modules) {
            int total = 0;
            boolean ok = true;
            for (String t : tokens) {
                int s = score(m, t);
                if (s < 0) {
                    ok = false;
                    break;
                }
                total += s;
            }
            if (!ok) {
                // also find a module by its settings: "hit range", "keep in hotbar", "glow"...
                StringBuilder names = new StringBuilder();
                for (dev.wraith.setting.Setting<?> st : m.getSettings()) names.append(st.getName().toLowerCase(Locale.ROOT)).append(' ');
                String all = names.toString();
                ok = true;
                for (String t : tokens) if (!all.contains(t)) { ok = false; break; }
                total = 500; // after modules that match by name or description
            }
            if (ok) {
                hits.add(m);
                scores.put(m, total);
            }
        }
        hits.sort((a, b) -> {
            int c = Integer.compare(scores.get(a), scores.get(b));
            return c != 0 ? c : a.getName().compareToIgnoreCase(b.getName());
        });
        return hits;
    }

    private static int score(Module m, String t) {
        String name = m.getName().toLowerCase(Locale.ROOT);
        if (name.startsWith(t)) return 0;
        for (String w : name.split("\\s+")) if (w.startsWith(t)) return 1;
        if (name.replace(" ", "").contains(t)) return 2;
        if (m.getCategory().title.toLowerCase(Locale.ROOT).startsWith(t)) return 3;
        if (m.getDescription().toLowerCase(Locale.ROOT).contains(t)) return 4;
        return -1;
    }
}
