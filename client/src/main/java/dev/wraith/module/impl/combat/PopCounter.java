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

    private final Map<UUID, Integer> pops = new HashMap<>();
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
        if (notify.get()) WraithClient.get().notifications().info(p.getName().getString(), "popped " + n + (n == 1 ? " totem" : " totems"));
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

    @Override
    public void onWorldChange() {
        pops.clear();
        names.clear();
    }
}
