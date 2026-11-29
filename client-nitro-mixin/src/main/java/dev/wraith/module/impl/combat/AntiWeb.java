package dev.wraith.module.impl.combat;

import dev.wraith.WraithClient;
import dev.wraith.combat.Combat;
import dev.wraith.combat.Input;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Rotator;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;

/**
 * Gets you out of cobwebs, fast.
 * <ul>
 *   <li><b>Water</b>: flick straight down and pour your water bucket onto the web. Water washes
 *   cobwebs away, so you're free a few ticks later; then the water is picked back up.</li>
 *   <li>No water (or in the Nether, where it can't be placed): cut the web with your sword.</li>
 *   <li>Webbed <b>and low</b>: hands over to Auto Retreat (if it's on) to pearl out and heal.</li>
 * </ul>
 * All through your own keys: number key, a real flick, right click (or held left click to cut).
 */
public final class AntiWeb extends Module {
    public final BooleanSetting water = add(new BooleanSetting("Use water", "Pour water on the web (falls back to cutting it with your sword)", true));
    public final BooleanSetting pickUp = add(new BooleanSetting("Pick water up", "Scoop the water back into the bucket once you're free", true));
    public final BooleanSetting cut = add(new BooleanSetting("Cut with sword", "Without water, break the web with your sword", true));
    public final BooleanSetting shears = nitro(new BooleanSetting("Prefer shears",
            "Cut with shears when you have them: they clear a web far faster than a sword", true));
    public final BooleanSetting ultrawarm = nitro(new BooleanSetting("Any hot dimension",
            "Skip water wherever it boils away (any ultrawarm dimension, not only the Nether)", true));
    public final NumberSetting retreatBelow = add(new NumberSetting("Retreat below", "Webbed at or below this health: let Auto Retreat pearl you out instead", 8, 0, 20, 1).suffix(" HP"));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How quick the flick down is (90 = a quick player)", 200, 60, 210, 5));

    private enum Step { IDLE, POUR, WAIT, SCOOP, CUT }

    private Step step = Step.IDLE;
    private int ticks, slot = -1, back = -1;
    private float savedYaw, savedPitch;
    private boolean cutting;

    public AntiWeb() {
        super("Anti Web", "Water (or your sword) gets you out of cobwebs in a flash", Category.COMBAT);
        icon(Icon.DROP);
        sections(Section.UHC, Section.SWORD, Section.MACE);
    }

    /** True if a cobweb overlaps your hitbox. */
    public static boolean webbed(ClientPlayerEntity p) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Box b = p.getBoundingBox();
        for (int x = (int) Math.floor(b.minX); x <= (int) Math.floor(b.maxX - 1e-4); x++)
            for (int y = (int) Math.floor(b.minY); y <= (int) Math.floor(b.maxY - 1e-4); y++)
                for (int z = (int) Math.floor(b.minZ); z <= (int) Math.floor(b.maxZ - 1e-4); z++)
                    if (mc.world.getBlockState(new BlockPos(x, y, z)).isOf(Blocks.COBWEB)) return true;
        return false;
    }

    public boolean isBusy() { return isEnabled() && step != Step.IDLE; }

    private void lookDown() {
        Rotator.configure(aimSpeed.getFloat(), 0f, true);
        Rotator.aimAngles(MinecraftClient.getInstance().player.getYaw(), 89.5f);
    }

    private boolean lookingAt(net.minecraft.block.Block block) {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.crosshairTarget instanceof BlockHitResult bhr && mc.crosshairTarget.getType() == HitResult.Type.BLOCK
                && mc.world.getBlockState(bhr.getBlockPos()).isOf(block);
    }

    private void stopCutting() {
        if (!cutting) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        dev.wraith.combat.Input.restore(mc.options.attackKey);
        cutting = false;
    }

    private void finish() {
        MinecraftClient mc = MinecraftClient.getInstance();
        stopCutting();
        if (step != Step.IDLE && mc.player != null) {
            if (back >= 0) InvUtil.as(this, () -> InvUtil.selectBack(back));
            Rotator.aimAngles(savedYaw, savedPitch); // look back where you were
        }
        InvUtil.release(this);
        step = Step.IDLE;
    }

    @Override
    protected void onDisable() { finish(); }

    private boolean use(int s) {
        boolean[] ok = {false};
        InvUtil.as(this, () -> {
            if (InvUtil.canSwitch(s)) ok[0] = dev.wraith.combat.Interact.useItem(s);
        });
        return ok[0];
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        if (mc.currentScreen != null) {
            if (step != Step.IDLE) finish();
            return;
        }
        boolean inWeb = webbed(p);
        if (step == Step.IDLE) {
            if (!inWeb || Combat.retreating() || p.isUsingItem()) return;
            // low and stuck: pearling out beats sitting in the web pouring water
            AutoRetreat retreat = WraithClient.get().modules().get(AutoRetreat.class);
            if (retreat.isEnabled() && p.getHealth() + p.getAbsorptionAmount() <= retreatBelow.get()) {
                retreat.trigger();
                return;
            }
            boolean nether = mc.world.getRegistryKey().equals(World.NETHER) || (ultrawarm.get() && mc.world.getDimension().ultrawarm());
            int bucket = water.get() && !nether ? InvUtil.findHotbar(Items.WATER_BUCKET, -1) : -1;
            int sword = cut.get() ? Combat.findSword() : -1;
            if (cut.get() && shears.get()) {
                int sh = InvUtil.findHotbar(Items.SHEARS, -1);
                if (sh >= 0) sword = sh;
            }
            if (bucket < 0 && sword < 0) return;
            back = p.getInventory().selectedSlot;
            savedYaw = p.getYaw();
            savedPitch = p.getPitch();
            ticks = 0;
            slot = bucket >= 0 ? bucket : sword;
            step = bucket >= 0 ? Step.POUR : Step.CUT;
            InvUtil.reserve(this, 600);
            lookDown();
            return;
        }
        InvUtil.reserve(this, 600);
        ticks++;
        switch (step) {
            case POUR -> {
                if (!inWeb) { finish(); return; }
                if (ticks > 15) { finish(); return; }
                if (!lookingAt(Blocks.COBWEB)) {
                    if (!Rotator.isActive()) lookDown();
                    return;
                }
                if (!InvUtil.slotHas(slot, Items.WATER_BUCKET)) { finish(); return; }
                if (use(slot)) { // water lands just above the web and washes it away
                    step = Step.WAIT;
                    ticks = 0;
                }
            }
            case WAIT -> {
                if (!webbed(p)) {
                    if (pickUp.get() && InvUtil.slotHas(slot, Items.BUCKET)) {
                        step = Step.SCOOP;
                        ticks = 0;
                        lookDown();
                    } else {
                        finish();
                    }
                } else if (ticks > 20) {
                    finish(); // the water didn't reach it: give your hands back, try again next tick
                }
            }
            case SCOOP -> {
                if (ticks > 10 || !InvUtil.slotHas(slot, Items.BUCKET)) { finish(); return; }
                if (Rotator.isActive() && p.getPitch() < 70f) return;
                if (use(slot)) finish(); // the bucket picks up the water source you're standing in
            }
            case CUT -> {
                if (!inWeb || ticks > 30) { finish(); return; }
                InvUtil.as(this, () -> InvUtil.select(slot));
                if (p.getInventory().selectedSlot != slot) return;
                if (!lookingAt(Blocks.COBWEB)) {
                    stopCutting();
                    if (!Rotator.isActive()) lookDown();
                    return;
                }
                dev.wraith.combat.Input.hold(mc.options.attackKey, true); // hold left click (a real press): vanilla mines the web
                cutting = true;
            }
            default -> { }
        }
    }

    @Override
    public String getSuffix() { return step == Step.IDLE ? null : "Escaping"; }

    @Override
    public void onWorldChange() {
        cutting = false;
        step = Step.IDLE;
        InvUtil.release(this);
    }
}
