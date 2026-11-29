package dev.wraith.module.impl.combat;

import dev.wraith.WraithClient;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Counts other players' totem pops and tells you (client-side notifications only). */
public final class PopCounter extends Module {
    public final BooleanSetting notify = add(new BooleanSetting("Notify", "Show a notification on every pop", true));
    public final BooleanSetting onDeath = add(new BooleanSetting("Report deaths", "Say how many totems someone popped when they die", true));

    public final BooleanSetting streaks = nitro(new BooleanSetting("Pop streaks",
            "Call out double and triple pops (pops within 4 seconds of each other) and how fast they re-totem between pops", true));
    public final BooleanSetting popLabels = nitro(new BooleanSetting("Pop labels", "Show each player's pop count above their head", true));

    private final Map<UUID, Integer> pops = new HashMap<>();
    private final Map<UUID, Long> lastPopAt = new HashMap<>();
    private final Map<UUID, Integer> streak = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();

    public PopCounter() {
        super("Pop Counter", "Counts enemy totem pops", Category.COMBAT);
        icon(Icon.TAG);
        sections(Section.CRYSTAL, Section.NETH_POT);
    }

    public int popsOf(PlayerEntity p) { return pops.getOrDefault(p.getUuid(), 0); }

    /** Called when the server reports a pop for another player. */
    public void onPop(PlayerEntity p) {
        WraithClient.get().modules().get(CrystalBot.class).onEnemyPop(p); // the bot follows up pops even if the counter is off
        dev.wraith.model.Sense.onPop(p); // the models learn how fast they re-totem
        if (!isEnabled()) return;
        int n = pops.merge(p.getUuid(), 1, Integer::sum);
        names.put(p.getUuid(), p.getName().getString());
        long now = System.currentTimeMillis();
        Long prev = lastPopAt.put(p.getUuid(), now);
        int run = prev != null && now - prev <= 4000 ? streak.merge(p.getUuid(), 1, Integer::sum) : 1;
        if (run == 1) streak.put(p.getUuid(), 1);
        String extra = "";
        if (streaks.get() && run >= 2) extra = (run == 2 ? " · DOUBLE POP" : run == 3 ? " · TRIPLE POP" : " · " + run + "x POP") + " (" + (now - prev) + " ms apart)";
        if (notify.get()) WraithClient.get().notifications().info(p.getName().getString(), "popped " + n + (n == 1 ? " totem" : " totems") + extra);
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || pops.isEmpty()) return;
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p.isDead() || p.getHealth() <= 0f) {
                Integer n = pops.remove(p.getUuid());
                if (n != null && onDeath.get()) WraithClient.get().notifications().success(p.getName().getString(), "died after " + n + (n == 1 ? " pop" : " pops"));
            }
        }
    }

    /** Pop counts above heads: called from the world render. */
    public void collectLabels() {
        if (!isEnabled() || !popLabels.get() || pops.isEmpty()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null) return;
        var t = dev.wraith.theme.Ui.theme();
        var bot = WraithClient.get().modules().get(CrystalBot.class);
        for (PlayerEntity p : mc.world.getPlayers()) {
            Integer n = pops.get(p.getUuid());
            if (n == null || p == mc.player || (bot.isEnabled() && bot.readout.get() && bot.isTarget(p))) continue; // the bot's readout already says it
            var bb = p.getBoundingBox();
            dev.wraith.render.WorldLabels.add((bb.minX + bb.maxX) / 2, bb.maxY + 0.6, (bb.minZ + bb.maxZ) / 2, t.accent, n + (n == 1 ? " pop" : " pops"));
        }
    }

    @Override
    public void onWorldChange() {
        pops.clear();
        names.clear();
        lastPopAt.clear();
        streak.clear();
    }
}
