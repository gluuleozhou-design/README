package dev.wraith.module.impl.combat;

import dev.wraith.combat.Combat;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Interact;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;

import java.util.HashMap;
import java.util.Map;

/**
 * The crystal hand. Everything goes through your own crosshair; it just never wastes a tick.
 * <ul>
 *   <li><b>Break</b>: the instant a crystal is under your crosshair it's hit (between ticks,
 *   where your own click would land), swapping to your sword first if you have Weakness.</li>
 *   <li><b>Place</b>: hold right click on obsidian or bedrock and crystals go down as fast as the
 *   spot frees up, capped at a crystals-per-second you choose.</li>
 *   <li><b>Obsidian assist</b>: right click the ground with crystals in hand and it puts
 *   obsidian down from your hotbar first, then the crystal on top.</li>
 * </ul>
 * Pair it with Crystal Optimizer so broken crystals vanish instantly and the next one can go
 * straight down.
 */
public final class CrystalMacro extends Module {
    public final BooleanSetting breakOn = add(new BooleanSetting("Break", "Hit crystals the moment your crosshair is on them", true));
    public final ModeSetting holding = add(new ModeSetting("Break while holding", "What you need in hand for auto breaks", "Crystal or weapon", "Crystal or weapon", "Crystal", "Anything"));
    public final BooleanSetting selfSafe = add(new BooleanSetting("Self-safety", "Never auto-break a crystal that would kill you (with no totem in hand) or pop you", true));
    public final BooleanSetting antiWeakness = add(new BooleanSetting("Anti-weakness", "With Weakness on you, swap to your sword for the hit and back", true));
    public final ModeSetting breakTiming = add(new ModeSetting("Break timing", "Tick: hit at the start of the tick like a normal click (safest). Instant: between ticks, a few ms sooner",
            "Tick", "Tick", "Instant"));
    public final BooleanSetting immunity = nitro(new BooleanSetting("Immunity timing",
            "When the player your crystal would hit is in their last few hurt frames, hold the break until they end (most of the blast is wasted inside them). Never on a crystal that would finish them", true));
    public final NumberSetting breakDelay = add(new NumberSetting("Break delay", "Wait this long after a crystal appears before hitting it", 0, 0, 150, 5).suffix(" ms"));
    public final BooleanSetting place = add(new BooleanSetting("Place while holding", "Hold right click on obsidian or bedrock to keep crystals going", true));
    public final NumberSetting cps = add(new NumberSetting("Max crystals/sec", "Top speed for placing and breaking (fast humans manage 10-14)", 12, 4, 20, 1));
    public final BooleanSetting obsidian = add(new BooleanSetting("Obsidian assist", "Right click the ground with crystals: obsidian first, then the crystal", true));

    private final Map<Integer, Long> seenAt = new HashMap<>();
    private final Map<Integer, Long> hitAt = new HashMap<>();
    private long lastBreak, lastPlace, lastObsidian;
    private int clock;

    public CrystalMacro() {
        super("Crystal Macro", "Instant breaks, held-click placing and obsidian assist", Category.COMBAT);
        icon(Icon.CRYSTAL);
        sections(Section.CRYSTAL);
        inline(cps);
    }

    private long gap() { return 1000L / Math.max(1, cps.tunedInt()); }

    private boolean allowedToBreak(ClientPlayerEntity p) {
        return switch (holding.get()) {
            case "Crystal" -> p.getMainHandStack().isOf(Items.END_CRYSTAL);
            case "Anything" -> true;
            default -> p.getMainHandStack().isOf(Items.END_CRYSTAL) || Combat.isWeapon(p.getMainHandStack());
        };
    }

    // ------------------------------------------------------------------ breaking

    @Override
    protected void onFrame(float dt) {
        if (breakTiming.is("Instant")) tryBreak();
    }

    private void tryBreak() {
        if (!breakOn.get()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null || mc.interactionManager == null || p.isUsingItem() || !allowedToBreak(p) || Combat.retreating()) return;
        HitResult hr = mc.crosshairTarget;
        if (!(hr instanceof EntityHitResult ehr) || !(ehr.getEntity() instanceof EndCrystalEntity crystal) || !crystal.isAlive()) return;
        long now = System.currentTimeMillis();
        long seen = seenAt.computeIfAbsent(crystal.getId(), k -> now);
        if (now - seen < breakDelay.tunedInt() || now - lastBreak < gap()) return;
        Long last = hitAt.get(crystal.getId());
        if (last != null && now - last < 100) return; // already hit it; give the server a moment
        if (selfSafe.get()) {
            float self = dev.wraith.combat.ExplosionDamage.damage(p, crystal.getPos(), dev.wraith.combat.ExplosionDamage.CRYSTAL, null);
            if (self >= dev.wraith.combat.ExplosionDamage.health(p) - 0.5f) return; // that one would pop or kill you
        }
        if (immunity.get() && holdForImmunity(mc, p, crystal)) return;
        if (!breakCrystal(p, crystal)) return;
        hitAt.put(crystal.getId(), now);
        lastBreak = now;
    }

    /**
     * The player this blast would hurt most is in the last 5 of their 10 hurt frames (250 ms or
     * less): a hit inside them only deals what's above the hit that started them, so wait those
     * ticks out. Earlier than that, break now: leaving a crystal up for long is worse than a
     * weaker blast. A blast that would pop or kill them always goes.
     */
    private static boolean holdForImmunity(MinecraftClient mc, ClientPlayerEntity p, EndCrystalEntity crystal) {
        net.minecraft.entity.player.PlayerEntity best = null;
        float bestDmg = 0f;
        for (var o : mc.world.getPlayers()) {
            if (o == p || !o.isAlive() || o.isSpectator() || o.squaredDistanceTo(crystal) > 12 * 12) continue;
            float d = dev.wraith.combat.ExplosionDamage.damage(o, crystal.getPos(), dev.wraith.combat.ExplosionDamage.CRYSTAL, null);
            if (d > bestDmg) { bestDmg = d; best = o; }
        }
        if (best == null || bestDmg < 1f) return false;
        if (bestDmg >= dev.wraith.combat.ExplosionDamage.health(best)) return false; // it finishes them: now
        return best.hurtTime > 0 && best.hurtTime <= 5;
    }

    private boolean breakCrystal(ClientPlayerEntity p, Entity crystal) {
        boolean weak = p.hasStatusEffect(StatusEffects.WEAKNESS) && !p.hasStatusEffect(StatusEffects.STRENGTH);
        int cur = p.getInventory().selectedSlot;
        if (weak && antiWeakness.get() && !Combat.isWeapon(p.getMainHandStack())) {
            int sword = Combat.findSword(); // the sword first, an axe only if there's no sword
            if (sword >= 0) {
                return dev.wraith.combat.Mace.swapAttack(sword, crystal, cur);
            }
        }
        return Combat.attackRaw(crystal);
    }

    // ------------------------------------------------------------------ placing

    @Override
    protected void onPreTick() {
        if (breakTiming.is("Tick")) tryBreak();
        if (++clock % 200 == 0) {
            long cut = System.currentTimeMillis() - 5000;
            seenAt.values().removeIf(t -> t < cut);
            hitAt.values().removeIf(t -> t < cut);
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null || mc.interactionManager == null || Combat.retreating()) return;
        if (!dev.wraith.combat.Keys.held(mc.options.useKey) || !p.getMainHandStack().isOf(Items.END_CRYSTAL)) return;
        BlockHitResult hit = Interact.crosshair();
        if (hit == null) return;
        long now = System.currentTimeMillis();
        BlockPos base = hit.getBlockPos();
        BlockState state = mc.world.getBlockState(base);
        boolean crystalBase = state.isOf(Blocks.OBSIDIAN) || state.isOf(Blocks.BEDROCK);
        if (!crystalBase) {
            if (obsidian.get()) obsidianAssist(mc, p, hit, now);
            return;
        }
        if (!place.get() || hit.getSide() != Direction.UP || now - lastPlace < gap()) return;
        if (!spaceFree(mc, base.up())) return;
        if (!Interact.use(p.getInventory().selectedSlot, hit)) return;
        lastPlace = now;
    }

    /** Two blocks of air above {@code pos}'s base and no entity (or live crystal) in the way. */
    private static boolean spaceFree(MinecraftClient mc, BlockPos above) {
        if (!mc.world.getBlockState(above).isAir()) return false;
        Box space = new Box(above.getX(), above.getY(), above.getZ(), above.getX() + 1, above.getY() + 2, above.getZ() + 1);
        return mc.world.getOtherEntities(null, space, e -> e.isAlive() && !e.isSpectator()).isEmpty();
    }

    private void obsidianAssist(MinecraftClient mc, ClientPlayerEntity p, BlockHitResult hit, long now) {
        if (hit.getSide() != Direction.UP || now - lastObsidian < 250) return;
        BlockPos target = hit.getBlockPos().up();
        if (!mc.world.getBlockState(target).isReplaceable()) return;
        if (!mc.world.getBlockState(target.up()).isAir()) return; // no room for a crystal on top
        int obby = InvUtil.findHotbar(Items.OBSIDIAN, -1);
        if (obby < 0) return;
        int cur = p.getInventory().selectedSlot;
        if (!InvUtil.canSwitch(obby) || !Interact.use(obby, hit)) return;
        InvUtil.selectBack(cur);
        lastObsidian = now;
        lastPlace = now - gap() + 50; // the crystal follows on the next tick
    }

    @Override
    public void onWorldChange() {
        seenAt.clear();
        hitAt.clear();
    }
}
