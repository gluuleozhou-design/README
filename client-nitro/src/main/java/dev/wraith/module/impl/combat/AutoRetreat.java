package dev.wraith.module.impl.combat;

import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Rotator;
import dev.wraith.combat.TargetFilter;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import dev.wraith.combat.PearlAim;
import net.minecraft.util.math.Vec3d;

import java.util.concurrent.ThreadLocalRandom;

/**
 * When you get low: every fighting module (Trigger Bot, Kill Aura, the mace and crystal macros,
 * Shield Stun, Auto Web) stands down, you flick up and throw an ender pearl away from the
 * fight (or in a random direction), then heal with a golden apple or healing potions, and the
 * fighting modules come back once you're healthy again.
 */
public final class AutoRetreat extends Module {
    public final TargetFilter targets = new TargetFilter(false);
    public final NumberSetting health = add(new NumberSetting("Retreat at", "Pull out at or below this health", 6, 1, 18, 1).suffix(" HP"));
    public final NumberSetting resume = add(new NumberSetting("Resume at", "Fight again once you're back up to this health", 14, 4, 20, 1).suffix(" HP"));
    public final ModeSetting direction = add(new ModeSetting("Pearl direction", "Away from the nearest enemy, or anywhere", "Away from enemies", "Away from enemies", "Random"));
    public final NumberSetting spread = add(new NumberSetting("Spread", "Random sideways variation of the throw", 40, 0, 120, 5).suffix("\u00b0"));
    public final NumberSetting upMin = add(new NumberSetting("Throw angle min", "Lowest upward angle for the pearl", 20, 5, 60, 1).suffix("\u00b0"));
    public final NumberSetting upMax = add(new NumberSetting("Throw angle max", "Highest upward angle for the pearl", 38, 5, 60, 1).suffix("\u00b0"));
    public final ModeSetting heal = add(new ModeSetting("Heal with", "What to heal with after the pearl", "Best available", "Best available", "Gapple", "Potion"));
    public final NumberSetting timeout = add(new NumberSetting("Give up after", "Resume fighting after this long even if you're still low", 10, 3, 30, 1).suffix(" s"));
    public final NumberSetting cooldown = add(new NumberSetting("Cooldown", "After a retreat that got you back up, wait this long before the next (a failed one retries in 1.5 s)", 15, 0, 60, 1).suffix(" s"));

    public final BooleanSetting smartLanding = nitro(new BooleanSetting("Smart landing",
            "Simulate the throws inside your spread and angles and pick one that lands on solid ground, clear of walls, lava and the void, as far from every enemy as it can", true));
    public final BooleanSetting pearlGuard = nitro(new BooleanSetting("Pearl damage guard",
            "A pearl landing costs 5 HP: when that would kill you (no totem in your offhand), heal first, then pearl", true));

    private enum Step { IDLE, AIM_PEARL, HEAL, EATING, POT_AIM }

    private Step step = Step.IDLE;
    private long started, lastEnd, lastPot, retryAt;
    private int ticks, back = -1, eatSlot = -1;
    private float wantYaw, wantPitch;
    private boolean forced, pearled, healFirst;

    private static final float PEARL_HIT = 5f;

    /** The best throw inside your spread and angles, or null: safe ground, no wall in front, far from them. */
    private float[] smartThrow(ClientPlayerEntity p, float base) {
        float lo = Math.min(upMin.getFloat(), upMax.getFloat()), hi = Math.max(upMin.getFloat(), upMax.getFloat());
        double half = spread.get() / 2;
        java.util.List<PlayerEntity> enemies = new java.util.ArrayList<>();
        for (PlayerEntity e : MinecraftClient.getInstance().world.getPlayers()) if (targets.valid(e) && e.squaredDistanceTo(p) < 48 * 48) enemies.add(e);
        record T(float yaw, float pitch, double score) {}
        java.util.List<T> ok = new java.util.ArrayList<>();
        int[] ticks = new int[1];
        for (int yi = -4; yi <= 4; yi++) {
            float yaw = base + (float) (half * yi / 4.0);
            for (int pi = 0; pi <= 4; pi++) {
                float pitch = -(lo + (hi - lo) * pi / 4f);
                Vec3d land = PearlAim.simulate(p, yaw, pitch, null, ticks, 64);
                if (land == null || !PearlAim.safeLanding(land)) continue;
                double away = Math.hypot(land.x - p.getX(), land.z - p.getZ());
                if (away < 6) continue; // a wall right in front: you'd land next to where you are
                double nearest = 64;
                for (PlayerEntity e : enemies) nearest = Math.min(nearest, e.getPos().distanceTo(land));
                double drop = p.getY() - land.y;
                double score = nearest + away * 0.25 - Math.max(0, drop - 3) * 0.5 - Math.max(0, land.y - p.getY() - 6) * 0.3;
                ok.add(new T(yaw, pitch, score));
            }
        }
        if (ok.isEmpty()) return null;
        ok.sort((a, b) -> Double.compare(b.score(), a.score()));
        T pick = ok.get(ThreadLocalRandom.current().nextInt(Math.min(3, ok.size()))); // one of the best few: never the same throw twice
        return new float[] {pick.yaw(), pick.pitch()};
    }

    /** Would the pearl's landing hit (5 HP) kill you right now? */
    private static boolean pearlWouldKill(ClientPlayerEntity p) {
        return p.getHealth() + p.getAbsorptionAmount() <= PEARL_HIT + 0.5f && !InvUtil.isTotem(p.getOffHandStack());
    }

    public AutoRetreat() {
        super("Auto Retreat", "Low? Pearl out, heal up, then the fighting modules resume", Category.COMBAT);
        icon(Icon.RETREAT);
        sections(Section.SWORD, Section.CRYSTAL, Section.MACE, Section.UHC, Section.POT, Section.NETH_POT);
        inline(health);
    }

    public boolean isRetreating() { return isEnabled() && step != Step.IDLE; }

    /** Start a retreat now, whatever your health (Anti Web asks for one when you're webbed and low). */
    public void trigger() {
        if (!isEnabled() || step != Step.IDLE) return;
        forced = true;
    }

    @Override
    protected void onDisable() { finish(false); }

    /**
     * End the retreat. A retreat that got you back up starts the normal cooldown; one that didn't
     * (no pearl, nothing left to eat, interrupted) may try again almost straight away, so you're
     * never left low with the fighting modules running and nothing coming to save you.
     */
    private void finish(boolean healed) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (step == Step.EATING) dev.wraith.combat.Input.restore(mc.options.useKey);
        if (step != Step.IDLE) {
            Rotator.stop();
            long now = System.currentTimeMillis();
            lastEnd = now;
            retryAt = healed ? now + cooldown.getInt() * 1000L : now + 1500;
            if (back >= 0) InvUtil.as(this, () -> InvUtil.selectBack(back));
        }
        InvUtil.release(this);
        step = Step.IDLE;
    }

    private PlayerEntity nearestEnemy(ClientPlayerEntity p) {
        PlayerEntity best = null;
        double bestD = 16 * 16;
        for (PlayerEntity e : MinecraftClient.getInstance().world.getPlayers()) {
            if (!targets.valid(e)) continue;
            double d = e.squaredDistanceTo(p);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    private int gapple() {
        int g = InvUtil.findHotbar(Items.GOLDEN_APPLE, -1);
        return g >= 0 ? g : InvUtil.findHotbar(Items.ENCHANTED_GOLDEN_APPLE, -1);
    }

    private int potion() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        for (int i = 0; i < 9; i++) if (AutoHealthPot.isHealing(p.getInventory().getStack(i))) return i;
        return -1;
    }

    private int pearlReady(ClientPlayerEntity p) {
        int pearl = InvUtil.findHotbar(Items.ENDER_PEARL, -1);
        return pearl >= 0 && !p.getItemCooldownManager().isCoolingDown(p.getInventory().getStack(pearl)) ? pearl : -1;
    }

    private boolean canHeal(ClientPlayerEntity p) {
        boolean g = !heal.is("Potion") && gapple() >= 0 && !p.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.REGENERATION);
        boolean pot = !heal.is("Gapple") && potion() >= 0;
        return g || pot;
    }

    private boolean aimed(ClientPlayerEntity p) {
        return Math.abs(MathHelper.wrapDegrees(p.getYaw() - wantYaw)) < 6f && Math.abs(p.getPitch() - wantPitch) < 6f;
    }

    /** Number key + right click, as this module (it holds your hands during the retreat). */
    private boolean use(int slot) {
        boolean[] ok = {false};
        InvUtil.as(this, () -> {
            if (InvUtil.canSwitch(slot)) ok[0] = dev.wraith.combat.Interact.useItem(slot);
        });
        return ok[0];
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        long now = System.currentTimeMillis();
        float hp = p.getHealth() + p.getAbsorptionAmount();
        // servers with less max health: never wait for health you can't reach
        float resumeAt = Math.min(resume.tuned(), p.getMaxHealth() - 1f);
        if (step == Step.IDLE) {
            boolean want = forced || hp <= health.tunedD();
            // Sentinel: one more blast or hit could finish you: out now, whatever your health reads
            if (!want && dev.wraith.model.Sense.active() && dev.wraith.model.Sense.doc().retreatOnSurvive
                    && dev.wraith.model.Sense.intent() == dev.wraith.model.Intent.SURVIVE) want = true;
            // all in (a kill is on the table): no backing off unless it's critical
            if (want && !forced && dev.wraith.model.Sense.active() && dev.wraith.model.Sense.intent() == dev.wraith.model.Intent.ALL_IN && hp > 4f) want = false;
            if (!want || mc.currentScreen != null || !p.isAlive() || (!forced && now < retryAt)) return;
            int pearl = pearlReady(p);
            if (pearl < 0 && !canHeal(p)) return; // nothing that would help: keep fighting, try again later
            healFirst = false;
            if (pearl >= 0 && pearlGuard.get() && pearlWouldKill(p)) {
                if (!canHeal(p)) return; // the pearl would finish you and nothing heals: stay and fight
                healFirst = true;
                pearl = -1; // heal first; the pearl follows once it's safe
            }
            forced = false;
            started = now;
            ticks = 0;
            pearled = false;
            back = p.getInventory().selectedSlot;
            InvUtil.reserve(this, 600);
            if (pearl >= 0) {
                ThreadLocalRandom r = ThreadLocalRandom.current();
                PlayerEntity enemy = direction.is("Away from enemies") ? nearestEnemy(p) : null;
                float base = enemy != null
                        ? (float) Math.toDegrees(Math.atan2(p.getZ() - enemy.getZ(), p.getX() - enemy.getX())) - 90f
                        : r.nextFloat() * 360f - 180f;
                float[] smart = smartLanding.get() ? smartThrow(p, base) : null;
                if (smart != null) {
                    wantYaw = smart[0];
                    wantPitch = smart[1];
                } else {
                    wantYaw = base + (float) r.nextDouble(-spread.get() / 2, spread.get() / 2 + 0.001);
                    float lo = Math.min(upMin.getFloat(), upMax.getFloat()), hi = Math.max(upMin.getFloat(), upMax.getFloat());
                    wantPitch = -(lo + r.nextFloat() * (hi - lo)); // negative pitch looks up
                }
                Rotator.configure(170f, 0f, true);
                Rotator.aimAngles(wantYaw, wantPitch);
                step = Step.AIM_PEARL;
            } else {
                step = Step.HEAL;
            }
            return;
        }
        if (mc.currentScreen != null || !p.isAlive() || now - started > timeout.getInt() * 1000L) {
            finish(hp >= resumeAt);
            return;
        }
        InvUtil.reserve(this, 600); // your hands are the retreat's until it's done
        ticks++;
        switch (step) {
            case AIM_PEARL -> {
                int pearl = pearlReady(p);
                if (pearl < 0) {                                  // thrown already, or none left
                    step = Step.HEAL;
                    ticks = 0;
                } else if (aimed(p)) {
                    if (use(pearl)) {
                        pearled = true;
                        step = Step.HEAL;
                        ticks = 0;
                    } else if (ticks > 20) {
                        step = Step.HEAL;                          // couldn't throw: heal where you are
                        ticks = 0;
                    }
                } else if (ticks > 20) {
                    step = Step.HEAL;
                    ticks = 0;
                } else if (!Rotator.isActive()) {
                    Rotator.aimAngles(wantYaw, wantPitch);
                }
            }
            case HEAL -> {
                if (healFirst && !pearlWouldKill(p) && pearlReady(p) >= 0) {
                    // healed enough to survive the landing: now the pearl
                    healFirst = false;
                    PlayerEntity enemy = direction.is("Away from enemies") ? nearestEnemy(p) : null;
                    float base = enemy != null
                            ? (float) Math.toDegrees(Math.atan2(p.getZ() - enemy.getZ(), p.getX() - enemy.getX())) - 90f
                            : ThreadLocalRandom.current().nextFloat() * 360f - 180f;
                    float[] smart = smartLanding.get() ? smartThrow(p, base) : null;
                    wantYaw = smart != null ? smart[0] : base;
                    wantPitch = smart != null ? smart[1] : -(upMin.getFloat() + upMax.getFloat()) / 2f;
                    Rotator.configure(170f, 0f, true);
                    Rotator.aimAngles(wantYaw, wantPitch);
                    step = Step.AIM_PEARL;
                    ticks = 0;
                    return;
                }
                if (hp >= resumeAt) {
                    finish(true);
                    return;
                }
                int g = heal.is("Potion") ? -1 : gapple();
                int pot = heal.is("Gapple") ? -1 : potion();
                if (healFirst && pot >= 0) g = -1; // healing to pearl: the instant potion first
                if (g >= 0 && !p.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.REGENERATION)) {
                    eatSlot = g;
                    InvUtil.as(this, () -> InvUtil.select(eatSlot));
                    if (p.getInventory().selectedSlot != eatSlot) return; // the switch goes next tick
                    dev.wraith.combat.Input.hold(mc.options.useKey, true); // hold right click (a real press), like eating by hand
                    step = Step.EATING;
                    ticks = 0;
                } else if (pot >= 0 && now - lastPot > 450) {
                    wantYaw = p.getYaw();
                    wantPitch = 86f;
                    Rotator.configure(170f, 0f, true);
                    Rotator.aimAngles(wantYaw, wantPitch);
                    step = Step.POT_AIM;
                    ticks = 0;
                } else if (p.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.REGENERATION) && gapple() >= 0) {
                    // regenerating from the last gapple: give it a moment, the next one won't help yet
                    if (ticks > 30) finish(false);
                } else {
                    finish(false); // nothing left to heal with: fight on, and retry once something helps
                }
            }
            case EATING -> {
                boolean gone = !p.getInventory().getStack(eatSlot).isOf(Items.GOLDEN_APPLE) && !p.getInventory().getStack(eatSlot).isOf(Items.ENCHANTED_GOLDEN_APPLE);
                if (p.getInventory().selectedSlot != eatSlot || ticks > 45 || (!p.isUsingItem() && ticks > 6) || gone) {
                    dev.wraith.combat.Input.restore(mc.options.useKey);
                    step = Step.HEAL;
                    ticks = 0;
                } else {
                    dev.wraith.combat.Input.hold(mc.options.useKey, true);
                }
            }
            case POT_AIM -> {
                if (p.getPitch() >= 80f) {
                    int pot = potion();
                    if (pot < 0 || use(pot)) {
                        lastPot = now;
                        step = Step.HEAL;
                        ticks = 0;
                    }
                } else if (ticks > 12) {
                    step = Step.HEAL;
                } else if (!Rotator.isActive()) {
                    Rotator.aimAngles(wantYaw, wantPitch);
                }
            }
            default -> { }
        }
    }

    @Override
    public String getSuffix() { return step == Step.IDLE ? null : "Retreating"; }

    @Override
    public void onWorldChange() {
        finish(false);
        retryAt = 0;
        forced = false;
    }
}
