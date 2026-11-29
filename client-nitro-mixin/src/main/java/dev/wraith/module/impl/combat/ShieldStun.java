package dev.wraith.module.impl.combat;

import dev.wraith.WraithClient;
import dev.wraith.combat.Combat;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Mace;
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
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;

/**
 * Shield play for sword and UHC fights.
 * <ul>
 *   <li><b>Stun</b>: your crosshair is on a raised shield (and you're in front of it): swap to the
 *   axe, hit to disable the shield, swap back. Optionally follow up with a weapon hit.</li>
 *   <li><b>Stun web</b>: the UHC combo: axe hit to disable the shield, then the knock-up hit as
 *   soon as the damage immunity from the blocked hit is over (hits inside it give no knockback),
 *   then a cobweb on the spot they'll land in, aimed past their body so it really goes down.</li>
 * </ul>
 * Every hit is sent at the start of the tick with your crosshair on them, like a normal click.
 */
public final class ShieldStun extends Module {
    public final TargetFilter targets = new TargetFilter(false);
    public final ModeSetting mode = add(new ModeSetting("Mode", "Stun, or the UHC stun web combo", "Stun", "Stun", "Stun web"));
    public final BooleanSetting swapBack = add(new BooleanSetting("Swap back", "Return to your weapon straight after", true));
    public final ModeSetting followUp = add(new ModeSetting("Follow-up hit", "Stun mode: hit again with your weapon the next tick", "Next tick", "Off", "Next tick")
            .visibleWhen(() -> mode.is("Stun")));
    public final ModeSetting secondHit = add(new ModeSetting("Second hit", "Stun web: what lands the knock-up hit", "Axe", "Axe", "Weapon")
            .visibleWhen(() -> mode.is("Stun web")));
    public final NumberSetting webDelay = add(new NumberSetting("Web delay", "Stun web: ticks after the knock-up before webbing", 1, 0, 6, 1).suffix(" ticks")
            .visibleWhen(() -> mode.is("Stun web")));
    public final BooleanSetting facing = add(new BooleanSetting("Only from the front", "Skip when you're behind the shield (it can't block you there)", true));
    public final BooleanSetting web = add(new BooleanSetting("Web after stun", "Stun mode: ask Auto Web to web them (if it's on)", false)
            .visibleWhen(() -> mode.is("Stun")));

    public final NumberSetting reaction = nitro(new NumberSetting("Reaction",
            "How long a shield has to be up before the axe goes in (0 = the first tick it blocks), varied a little each time", 0, 0, 300, 10).suffix(" ms"));
    public final NumberSetting restun = nitro(new NumberSetting("Re-stun gap", "Least time between two stuns", 350, 150, 1500, 25).suffix(" ms"));
    public final BooleanSetting retryAxe = nitro(new BooleanSetting("Retry the axe",
            "Stun mode: their shield is still up two ticks after the axe (the hit didn't register), so axe again before the follow-up", true));

    private LivingEntity blocker;
    private long blockingSince, reactionRoll;
    private boolean retried;

    private enum Step { IDLE, SECOND, WEB }

    private Step step = Step.IDLE;
    private LivingEntity target;
    private int wait, stepTicks, home = -1;
    private long lastStun;

    public ShieldStun() {
        super("Shield Stun", "Axe-breaks raised shields; UHC stun web combo", Category.COMBAT);
        icon(Icon.AXE);
        sections(Section.SWORD, Section.UHC, Section.NETH_POT);
        targets.settings().forEach(this::add);
    }

    private boolean onCrosshair(ClientPlayerEntity p, LivingEntity t) {
        return targets.valid(t) && Combat.rayHits(t, p.getRotationVector(), p.getEntityInteractionRange(), false);
    }

    @Override
    protected void onPreTick() {
        WraithClient.get().modules().get(AutoWeb.class).comboTick();
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null || mc.interactionManager == null || p.isUsingItem() || Combat.retreating()) return;
        int cur = p.getInventory().selectedSlot;
        switch (step) {
            case SECOND -> {
                // The follow-up hit, retried every tick until it really goes out.
                LivingEntity t = target;
                boolean webCombo = mode.is("Stun web");
                if (t == null || !targets.valid(t) || ++stepTicks > (webCombo ? 30 : 6)) {
                    finishCombo(p);
                    return;
                }
                if (webCombo) {
                    // A hit blocked by the shield still starts their 10-tick damage immunity, and hits
                    // inside it give no knockback, so the knock-up waits until it's over (+ your ping).
                    // The client can't see that immunity (blocked hits don't flash), so it's counted.
                    if (t.hurtTime >= 8 && stepTicks >= 10) {
                        // someone else's hit just knocked them up: straight to the web
                        step = Step.WEB;
                        stepTicks = 0;
                        wait = webDelay.getInt();
                        if (wait == 0) webNow();
                        return;
                    }
                    if (stepTicks < 10 + Combat.pingTicks() || t.hurtTime > 1) return;
                }
                if (!dev.wraith.combat.Input.aimingAt(t)) return;
                if (!webCombo && retryAxe.get() && !retried && stepTicks >= 2 && t.isBlocking()) {
                    int axe = Mace.findAxe();
                    if (axe >= 0 && (axe == cur ? Combat.attackRaw(t) : Mace.swapAttack(axe, t, -1))) {
                        retried = true;
                        stepTicks = 0;
                    }
                    return;
                }
                boolean hit;
                if (mode.is("Stun web")) {
                    int slot = secondHit.is("Axe") ? Mace.findAxe() : Combat.findSword();
                    hit = slot < 0 || slot == cur ? Combat.attackRaw(t) : Mace.swapAttack(slot, t, -1);
                } else {
                    hit = Combat.attack(t);
                }
                if (!hit) return; // try again next tick
                if (mode.is("Stun web")) {
                    step = Step.WEB;
                    stepTicks = 0;
                    wait = webDelay.getInt();
                    if (wait == 0) webNow();
                } else {
                    finishCombo(p);
                }
                return;
            }
            case WEB -> {
                if (wait-- > 0) return;
                webNow();
                return;
            }
            default -> { }
        }
        if (!(mc.targetedEntity instanceof LivingEntity t) || !targets.valid(t) || !t.isBlocking()) {
            blocker = null;
            return;
        }
        long nowMs = System.currentTimeMillis();
        if (t != blocker) {
            blocker = t;
            blockingSince = nowMs;
            int r = reaction.getInt();
            reactionRoll = r <= 0 ? 0 : r + java.util.concurrent.ThreadLocalRandom.current().nextInt(-r / 5, r / 5 + 1);
        }
        if (nowMs - blockingSince < reactionRoll) return;
        if (nowMs - lastStun < restun.getInt()) return;
        if (facing.get()) {
            Vec3d toUs = p.getPos().subtract(t.getPos()).normalize();
            if (t.getRotationVector().dotProduct(toUs) <= 0) return;
        }
        int axe = Mace.findAxe();
        if (axe < 0) return;
        // Stun web stays on the axe for the knock-up hit (a swap back here would use up the next
        // tick's only hotbar switch, and the knock-up could never go out).
        boolean combo = mode.is("Stun web") || followUp.is("Next tick");
        int returnTo = swapBack.get() ? cur : -1;
        boolean hit = axe == cur ? Combat.attackRaw(t) : Mace.swapAttack(axe, t, mode.is("Stun web") ? -1 : returnTo);
        if (!hit) return; // vanilla's crosshair isn't on them yet
        lastStun = System.currentTimeMillis();
        retried = false;
        target = t;
        home = mode.is("Stun web") ? returnTo : -1;
        stepTicks = 0;
        if (combo) step = Step.SECOND;
        if (mode.is("Stun") && web.get()) {
            AutoWeb w = WraithClient.get().modules().get(AutoWeb.class);
            if (w.isEnabled()) w.webTarget(t, false);
        }
    }

    private void webNow() {
        step = Step.IDLE;
        AutoWeb aw = WraithClient.get().modules().get(AutoWeb.class);
        if (target != null && target.isAlive()) aw.webTarget(target, true, home);
        if (!aw.isWebbing() && home >= 0) InvUtil.selectBack(home); // no web this time: back to the sword anyway
        home = -1;
    }

    private void finishCombo(ClientPlayerEntity p) {
        step = Step.IDLE;
        if (home >= 0 && p != null) InvUtil.selectBack(home);
        home = -1;
    }

    @Override
    public String getSuffix() { return mode.get(); }

    @Override
    public void onWorldChange() {
        step = Step.IDLE;
        target = null;
    }
}
