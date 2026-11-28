package dev.wraith.module.impl.combat;

import dev.wraith.combat.AnchorController;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Rotator;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/**
 * Water bucket clutch: on a dangerous fall it flicks your view down, places water just before
 * you land, and (optionally) scoops it back up once you're safe.
 */
public final class WaterClutch extends Module {
    public final NumberSetting minFall = add(new NumberSetting("Min fall", "Only clutch falls at least this long", 5, 3, 40, 1).suffix(" blocks"));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How quick the downward flick is (90 = a quick player)", 140, 40, 210, 5));
    public final BooleanSetting pickUp = add(new BooleanSetting("Pick up water", "Scoop the water back up after landing", true));

    public final BooleanSetting snowFallback = nitro(new BooleanSetting("Powder snow fallback",
            "Use a powder snow bucket when there's no water bucket, and always in the Nether (water boils away there; powder snow still stops the fall)", true));
    public final BooleanSetting skipSoft = nitro(new BooleanSetting("Skip soft landings",
            "Don't clutch when you're about to land in water, powder snow, a cobweb, slime, honey or hay (they already save you)", true));

    private enum Step { IDLE, AIM, PICKUP }

    private Step step = Step.IDLE;
    private int ticks, back = -1;

    public WaterClutch() {
        super("Water Clutch", "Places water under you to survive big falls", Category.COMBAT);
        icon(Icon.BUCKET);
        sections(Section.UHC);
        inline(minFall);
    }

    /** Distance from your feet to the ground below, or -1 if nothing within 12 blocks. */
    private static double groundBelow(ClientPlayerEntity p) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Vec3d from = p.getPos();
        BlockHitResult r = mc.world.raycast(new RaycastContext(from, from.add(0, -12, 0), RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.ANY, p));
        return r.getType() == HitResult.Type.MISS ? -1 : from.y - r.getPos().y;
    }

    /** The bucket to clutch with: water, or powder snow (always powder snow in the Nether), or -1. */
    private int clutchSlot(MinecraftClient mc) {
        boolean boils = mc.world.getDimension().ultrawarm();
        int water = boils ? -1 : InvUtil.findHotbar(Items.WATER_BUCKET, -1);
        if (water >= 0 || !snowFallback.get()) return water;
        return InvUtil.findHotbar(Items.POWDER_SNOW_BUCKET, -1);
    }

    /** What you'll land on already breaks the fall. */
    private static boolean softLanding(ClientPlayerEntity p) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Vec3d from = p.getPos();
        BlockHitResult r = mc.world.raycast(new RaycastContext(from, from.add(0, -12, 0), RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.ANY, p));
        if (r.getType() == HitResult.Type.MISS) return false;
        net.minecraft.util.math.BlockPos b = r.getBlockPos();
        var st = mc.world.getBlockState(b);
        if (!st.getFluidState().isEmpty()) return true;
        return st.isOf(net.minecraft.block.Blocks.POWDER_SNOW) || st.isOf(net.minecraft.block.Blocks.COBWEB) || st.isOf(net.minecraft.block.Blocks.SLIME_BLOCK)
                || st.isOf(net.minecraft.block.Blocks.HONEY_BLOCK) || st.isOf(net.minecraft.block.Blocks.HAY_BLOCK);
    }

    private boolean use(MinecraftClient mc, ClientPlayerEntity p, int slot) {
        if (!InvUtil.canSwitch(slot)) return false;
        back = p.getInventory().selectedSlot;
        dev.wraith.combat.Interact.useItem(slot); // number key + right click
        InvUtil.selectBack(back);
        return true;
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null || mc.interactionManager == null || p.isGliding() || AnchorController.isRunning()) {
            if (step == Step.AIM) Rotator.stop();
            step = Step.IDLE;
            return;
        }
        switch (step) {
            case IDLE -> {
                if (p.isOnGround() || p.isTouchingWater() || p.fallDistance < minFall.get() || p.getVelocity().y > -0.5) return;
                double g = groundBelow(p);
                double speed = -p.getVelocity().y;
                if (g < 0 || g > Math.max(3.5, speed * 3.5)) return; // start the flick ~3 ticks out
                if (clutchSlot(mc) < 0) return;
                if (skipSoft.get() && softLanding(p)) return;
                // Don't ruin a mace smash: falling onto someone with a mace is on purpose.
                if (dev.wraith.WraithClient.get().modules().get(dev.wraith.module.impl.mace.AutoMace.class).diving()) return;
                if (dev.wraith.combat.Mace.isMace(p.getMainHandStack())) return;
                Rotator.configure(aimSpeed.getFloat(), 0f, true);
                Rotator.aimAngles(p.getYaw(), 89f);
                step = Step.AIM;
                ticks = 0;
            }
            case AIM -> {
                if (p.isOnGround() || p.isTouchingWater() || ++ticks > 12) {
                    step = pickUp.get() && p.isTouchingWater() ? Step.PICKUP : Step.IDLE;
                    ticks = 0;
                    return;
                }
                if (p.getPitch() < 75f) {
                    if (!Rotator.isActive()) Rotator.aimAngles(p.getYaw(), 89f);
                    return;
                }
                double g = groundBelow(p);
                if (g < 0 || g > 2.75) return; // still out of reach (your eyes must be within 4.5 blocks of the ground)
                int bucket = clutchSlot(mc);
                if (bucket >= 0 && use(mc, p, bucket)) {
                    step = pickUp.get() ? Step.PICKUP : Step.IDLE;
                    ticks = 0;
                }
            }
            case PICKUP -> {
                if (++ticks < 3) return;
                if (ticks > 20) {
                    step = Step.IDLE;
                    return;
                }
                int empty = InvUtil.findHotbar(Items.BUCKET, -1);
                if (empty < 0 || p.getPitch() < 60f) {
                    step = Step.IDLE;
                    return;
                }
                if (p.isOnGround() || p.isTouchingWater()) {
                    use(mc, p, empty);
                    step = Step.IDLE;
                }
            }
        }
    }

    @Override
    public void onWorldChange() { step = Step.IDLE; }
}
