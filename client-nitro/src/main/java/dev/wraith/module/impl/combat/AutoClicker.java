package dev.wraith.module.impl.combat;

import dev.wraith.combat.Combat;
import dev.wraith.combat.Input;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Keys;
import dev.wraith.combat.Rules;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.hit.HitResult;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Clicks for you, built for 1.8 PvP (a 1.8 server from this 1.21.4 client): left click is your
 * attack key, right click your use key, whatever they're bound to.
 * <p>
 * It works like a finger, not a switch: while you hold the button it plays whole clicks on it
 * (down for a moment, up, a gap, down again) through Minecraft's own mouse and keyboard handler,
 * so vanilla, keystroke displays and CPS counters see every click go down and come up, exactly
 * like a fast clicker's. Because the button really comes up between clicks, holding it never
 * triggers this client's half-second lockout after a swing at thin air (that lockout only lasts
 * while the button stays down), so it clicks on air too, like on 1.8.
 * <p>
 * The timing is shaped like a hand: a base speed that drifts inside your CPS range, the pattern
 * you pick (natural, butterfly pairs, jitter, steady), occasional bursts and skipped clicks, and
 * never past what one finger can do (presses at least 30 ms apart, at most 20 a second, your own
 * clicks included). With the crosshair on a block it stops clicking and just holds, so you can
 * still mine (Break blocks).
 */
public final class AutoClicker extends Module {
    public final ModeSetting button = add(new ModeSetting("Button", "Which button it clicks: left (attack) or right (use: placing blocks, throwing)", "Left", "Left", "Right"));
    public final ModeSetting activation = add(new ModeSetting("Activation",
            "Hold button: clicks while you hold that button (or whatever key it's bound to). Always: clicks on its own (left click: only with the crosshair on someone)",
            "Hold button", "Hold button", "Always"));
    public final NumberSetting cpsMin = add(new NumberSetting("CPS min", "Slowest clicking", 10, 1, 20, 1));
    public final NumberSetting cpsMax = add(new NumberSetting("CPS max", "Fastest clicking (20 is the most one finger can)", 14, 1, 20, 1));
    public final ModeSetting pattern = add(new ModeSetting("Pattern",
            "Natural: a hand's timing around the current speed. Butterfly: quick pairs of clicks (two fingers) with gaps. Jitter: fast and uneven. Steady: even spacing",
            "Natural", "Natural", "Butterfly", "Jitter", "Steady"));
    public final NumberSetting drift = add(new NumberSetting("Drift", "How much the base speed wanders inside your range over a few seconds", 0.6, 0, 1, 0.05));
    public final NumberSetting spikeChance = add(new NumberSetting("Burst chance", "Chance per click of a short burst a few CPS faster", 4, 0, 30, 1).suffix("%"));
    public final NumberSetting dropChance = add(new NumberSetting("Skip chance", "Chance per click of a missed click", 3, 0, 30, 1).suffix("%"));
    public final BooleanSetting breakBlocks = add(new BooleanSetting("Break blocks",
            "Left click: with the crosshair on a block it stops clicking and holds the button, so you can mine", true));
    public final BooleanSetting targetsOnly = add(new BooleanSetting("Only on players and mobs",
            "Left click: no clicks at thin air, only with the crosshair on someone", false));
    public final BooleanSetting playersOnly = add(new BooleanSetting("Players only", "Left click: no clicks on mobs", false));
    public final BooleanSetting weaponOnly = add(new BooleanSetting("Weapon only", "Left click: only with a sword or axe in hand", false));
    public final ModeSetting charge = add(new ModeSetting("Attack charge",
            "Ignore: click at your CPS (1.8 has no charge). Wait on 1.9+: on a 1.9+ server, wait for the charge before a click on someone. Always wait: every click on someone waits for it",
            "Ignore", "Ignore", "Wait on 1.9+", "Always wait"));
    public final NumberSetting chargeAt = add(new NumberSetting("Charge needed", "When waiting: how charged the attack must be", 0.95, 0.5, 1.0, 0.01));
    public final BooleanSetting rightItemsOnly = nitro(new BooleanSetting("Only with something to use",
            "Right click: only clicks with blocks, crystals or throwables in a hand (no clicking with a sword or an empty hand)", true));
    public final NumberSetting blockHitChance = add(new NumberSetting("Block hit chance",
            "Left click, 1.8: chance after a hit to tap a quick sword block (halves the next hit you take; ViaVersion turns it into 1.8 blocking)", 0, 0, 100, 5).suffix("%"));
    public final NumberSetting blockHitTicks = add(new NumberSetting("Block hit length", "How long each block hit holds right click", 1, 1, 4, 1).suffix(" ticks"));

    /** The finger: down (and until when), or up (and when it goes down next). */
    private boolean down, mining, running;
    private long downUntil, nextDown;
    private double base = -1, baseVel;
    private int burstLeft, butterflyPhase, blockHold;
    private long lastInterval = 80;
    private final long[] recent = new long[40];
    private int recentIdx;
    private String status = "";

    public AutoClicker() {
        super("Auto Clicker", "Clicks left or right like a fast finger, seen by keystroke displays (built for 1.8 PvP)", Category.COMBAT);
        icon(Icon.MOUSE);
        sections(Section.SWORD, Section.UHC);
        inline(cpsMax);
    }

    @Override
    protected void onDisable() {
        stop(MinecraftClient.getInstance());
        endBlockHit();
        base = -1;
    }

    @Override
    public void onWorldChange() {
        running = down = mining = false;
        blockHold = 0;
    }

    private boolean left() { return button.is("Left"); }

    private KeyBinding key(MinecraftClient mc) { return left() ? mc.options.attackKey : mc.options.useKey; }

    private boolean holdMode() { return activation.is("Hold button"); }

    private void endBlockHit() {
        if (blockHold > 0) Input.restore(MinecraftClient.getInstance().options.useKey);
        blockHold = 0;
    }

    /** Someone the crosshair is on that left click may hit, or null. */
    private Entity target(MinecraftClient mc) {
        Entity e = mc.targetedEntity;
        if (!(e instanceof LivingEntity le) || !le.isAlive() || e instanceof ArmorStandEntity) return null;
        if (playersOnly.get() && !(e instanceof PlayerEntity)) return null;
        return e;
    }

    private boolean waitForCharge() {
        return left() && (charge.is("Always wait") || (charge.is("Wait on 1.9+") && !Rules.legacy()));
    }

    /** Whether it should be clicking at all right now. */
    private boolean wanted(MinecraftClient mc, ClientPlayerEntity p) {
        if (mc.currentScreen != null) {
            status = "menu open";
            return false;
        }
        if (Combat.retreating() || InvUtil.handsBusy()) {
            status = "hands busy";
            return false;
        }
        if (left() && weaponOnly.get() && !Combat.isWeapon(p.getMainHandStack())) {
            status = "no weapon";
            return false;
        }
        if (holdMode() && !Keys.held(key(mc))) {
            status = "hold " + (left() ? "left" : "right");
            return false;
        }
        return true;
    }

    /** Stops clicking: the finger comes up unless you're the one holding the button. */
    private void stop(MinecraftClient mc) {
        if (!running) return;
        running = false;
        if (mc.player != null && mc.options != null) {
            KeyBinding kb = key(mc);
            if (down && !Keys.held(kb)) Input.finger(kb, false);
        }
        down = mining = false;
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;
        if (blockHold > 0 && --blockHold == 0) Input.restore(mc.options.useKey);
    }

    @Override
    protected void onFrame(float dt) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null || mc.options == null || !wanted(mc, p)) {
            stop(mc);
            return;
        }
        KeyBinding kb = key(mc);
        long now = System.currentTimeMillis();
        if (!running) {
            // you just pressed the button yourself (hold mode): that first click is yours; the
            // finger lifts after a moment and the clicking starts from there
            running = true;
            down = holdMode() && kb.isPressed();
            downUntil = now + 30 + ThreadLocalRandom.current().nextInt(30);
            nextDown = now + (down ? 60 : 10) + ThreadLocalRandom.current().nextInt(30);
            mining = false;
        }
        if (!left() && p.isUsingItem()) {
            // eating, drinking, drawing a bow, blocking: the button stays down for it, no clicks
            if (!down && holdMode()) Input.finger(kb, true);
            down = true;
            downUntil = Long.MAX_VALUE;
            status = "using";
            return;
        }
        if (downUntil == Long.MAX_VALUE) downUntil = now; // done using: back to clicking
        boolean onBlock = left() && mc.crosshairTarget != null && mc.crosshairTarget.getType() == HitResult.Type.BLOCK;
        // Break blocks: on a block the button just stays down (you're holding it) so mining goes on
        if (left() && holdMode() && breakBlocks.get() && onBlock && target(mc) == null) {
            if (!down) Input.finger(kb, true);
            down = mining = true;
            status = "mining";
            return;
        }
        if (mining) {
            // off the block: lift and get back to clicking
            mining = false;
            Input.finger(kb, false);
            down = false;
            nextDown = now + 20 + ThreadLocalRandom.current().nextInt(30);
            return;
        }
        if (down) {
            if (now >= downUntil) {
                Input.finger(kb, false);
                down = false;
            }
            return;
        }
        if (now < nextDown || blockHold > 0) return;
        // time for the next click: should it go down now?
        Entity t = left() ? target(mc) : null;
        if (!left() && rightItemsOnly.get() && !rapidUse(p.getMainHandStack()) && !rapidUse(p.getOffHandStack())) {
            status = "nothing to use";
            nextDown = now + 30;
            return;
        }
        if (left()) {
            boolean onAir = mc.crosshairTarget == null || mc.crosshairTarget.getType() == HitResult.Type.MISS;
            boolean clicksHere = t != null || (holdMode() && !targetsOnly.get() && (onAir || onBlock));
            if (!clicksHere) {
                status = "no target";
                nextDown = now + 10;
                return;
            }
            if (t != null && waitForCharge() && Combat.cooldown() < chargeAt.getFloat()) {
                status = "charging";
                return;
            }
            if (t != null && !Combat.canAttackNow()) {
                nextDown = now + 8; // another module hit this tick: a moment later
                return;
            }
        }
        if (Input.gameplayBlocked() || !Input.paceAllows(kb)) {
            nextDown = now + 8;
            return;
        }
        long interval = delay();
        lastInterval = interval;
        nextDown = now + interval;
        if (ThreadLocalRandom.current().nextInt(100) < dropChance.getInt()) {
            status = "clicking";
            return; // a missed click: the finger came down late
        }
        Input.finger(kb, true);
        down = true;
        long hold = Math.max(14, Math.min(interval * 55 / 100, 28 + ThreadLocalRandom.current().nextInt(38)));
        downUntil = now + hold;
        if (t != null) Combat.noteAttack();
        recent[recentIdx] = now;
        recentIdx = (recentIdx + 1) % recent.length;
        status = "clicking";
        if (left() && Rules.legacy() && t != null && blockHitChance.getInt() > 0 && Combat.isWeapon(p.getMainHandStack())
                && ThreadLocalRandom.current().nextInt(100) < blockHitChance.getInt()) {
            Input.hold(mc.options.useKey, true);
            blockHold = blockHitTicks.getInt() + 1;
        }
    }

    /** Milliseconds to the next click: the drifting base speed shaped by the pattern, bursts included. */
    private long delay() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double lo = Math.min(cpsMin.tunedD(), cpsMax.tunedD()), hi = Math.max(cpsMin.tunedD(), cpsMax.tunedD());
        if (base < 0) base = lo + (hi - lo) * r.nextDouble();
        // the base speed wanders like a hand: a slow random walk inside the range, pulled to the middle
        double mid = (lo + hi) / 2;
        baseVel = baseVel * 0.92 + r.nextGaussian() * 0.35 * drift.get() - (base - mid) * 0.02;
        base = Math.max(lo, Math.min(hi, base + baseVel));
        double cps = base;
        if (burstLeft > 0) {
            burstLeft--;
            cps = Math.min(20, cps + 3);
        } else if (r.nextInt(100) < spikeChance.getInt()) {
            burstLeft = 3 + r.nextInt(4);
        }
        cps = Math.max(1, Math.min(20, cps));
        double ms = 1000.0 / cps;
        switch (pattern.get()) {
            case "Butterfly" -> {
                // two fingers: a quick pair, then a longer gap, averaging the same speed
                butterflyPhase ^= 1;
                double quick = 32 + r.nextDouble() * 22;
                ms = butterflyPhase == 1 ? quick : Math.max(quick, 2 * ms - quick);
            }
            case "Jitter" -> ms *= 0.6 + r.nextDouble() * 0.8;
            case "Steady" -> ms += r.nextDouble() * 6 - 3;
            default -> ms *= Math.max(0.7, Math.min(1.35, 1 + r.nextGaussian() * 0.12));
        }
        return Math.max(31, Math.round(ms)); // a finger needs 30 ms between presses
    }

    /** Clicks in the last second. */
    /** Things a fast right click is for: blocks to place, crystals, and throwables. */
    private static boolean rapidUse(net.minecraft.item.ItemStack s) {
        if (s.isEmpty()) return false;
        if (s.getItem() instanceof net.minecraft.item.BlockItem) return true;
        return s.isOf(net.minecraft.item.Items.END_CRYSTAL) || s.isOf(net.minecraft.item.Items.SNOWBALL) || s.isOf(net.minecraft.item.Items.EGG)
                || s.isOf(net.minecraft.item.Items.EXPERIENCE_BOTTLE) || s.isOf(net.minecraft.item.Items.FIREWORK_ROCKET)
                || s.isOf(net.minecraft.item.Items.WIND_CHARGE) || s.isOf(net.minecraft.item.Items.SPLASH_POTION)
                || s.isOf(net.minecraft.item.Items.ENDER_PEARL);
    }

    private int cps() {
        long now = System.currentTimeMillis();
        int n = 0;
        for (long t : recent) if (now - t <= 1000) n++;
        return n;
    }

    @Override
    public String getSuffix() {
        int c = cps();
        return (left() ? "L " : "R ") + (c > 0 || status.equals("clicking") ? c + " CPS" : status);
    }
}
