package dev.wraith.module.impl.cart;

import dev.wraith.WraithClient;
import dev.wraith.combat.AnchorController;
import dev.wraith.combat.Carts;
import dev.wraith.combat.HotbarStock;
import dev.wraith.combat.Interact;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Placements;
import dev.wraith.combat.Rotator;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.module.Triggerable;
import dev.wraith.module.impl.combat.AutoTotem;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.KeybindSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.vehicle.TntMinecartEntity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Xbow: a safe anchor for carts. Right click with a loaded crossbow on the ground (or press the
 * key) and it lays a rail where you're looking, puts a TNT minecart on it, lights a fire in the
 * spot between you and the cart (where Safe Anchor puts its glowstone, straight or diagonal),
 * then shoots the crossbow at the cart through the fire: the arrow catches fire on the way and
 * sets the cart off. Each step is your number key for the item and a right click, one per tick,
 * with the camera turning onto each target; the order is yours to pick.
 */
public final class AutoXbow extends Module implements Triggerable {
    public final KeybindSetting key = add(new KeybindSetting("Key", "Press to xbow where you're looking", dev.wraith.keybind.Keybind.NONE));
    public final BooleanSetting onClick = add(new BooleanSetting("Crossbow right click", "Right clicking the ground with a loaded crossbow starts it (instead of shooting straight away)", true));
    public final ModeSetting order = add(new ModeSetting("Order", "Which goes first",
            "Rail, cart, fire, shoot", "Rail, cart, fire, shoot", "Rail, fire, cart, shoot", "Fire, rail, cart, shoot"));
    public final BooleanSetting fire = add(new BooleanSetting("Light fire", "Flint and steel (or a fire charge) between you and the cart, so the crossbow arrow catches fire on its way in: a crossbow arrow only sets a cart off burning", true));
    public final NumberSetting cartSlot = add(new NumberSetting("Cart slot", "Hotbar slot you keep TNT minecarts in (0 = any empty slot)", 0, 0, 9, 1));
    public final NumberSetting railSlot = add(new NumberSetting("Rail slot", "Hotbar slot you keep rails in (0 = any empty slot)", 0, 0, 9, 1));
    public final BooleanSetting keepCarts = add(new BooleanSetting("Keep carts in hotbar", "No TNT minecart in your hotbar: move some in from your inventory", true));
    public final BooleanSetting keepRails = add(new BooleanSetting("Keep rails in hotbar", "No rails in your hotbar: move some in from your inventory", true));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How fast the camera turns between the steps", 140, 60, 210, 5));
    public final BooleanSetting switchBack = add(new BooleanSetting("Switch back", "Back to the slot you were on afterwards", true));
    public final BooleanSetting blastGuard = nitro(new BooleanSetting("Blast guard",
            "Won't xbow a spot whose blast would hurt you too much where you stand (never one that would kill you)", true));
    public final NumberSetting maxSelf = nitro(new NumberSetting("Max self damage", "Most the cart's blast may take from you", 8, 1, 20, 1).suffix(" HP")
            .visibleWhen(blastGuard::get));

    private enum Step { RAIL, CART, FIRE, SHOOT }

    private List<Step> plan = new ArrayList<>();
    private int index = -1, stepTicks, totalTicks, startSlot = -1;
    private BlockPos cell, fireCell;
    private Placements.Plan railPlan;
    private final HotbarStock stock = new HotbarStock();

    public AutoXbow() {
        super("Auto Xbow", "Rail, TNT cart, fire, crossbow shot: a safe anchor for carts", Category.COMBAT);
        icon(Icon.CROSSBOW);
        sections(Section.CART);
        inline(aimSpeed);
    }

    @Override
    public KeybindSetting triggerKey() { return key; }

    @Override
    public void trigger() { start(false); }

    public boolean isRunning() { return isEnabled() && index >= 0; }

    public boolean blocksInput() { return isEnabled() && stock.blocksInput(); }

    public boolean stocking() { return isEnabled() && stock.busy(); }

    @Override
    protected void onDisable() {
        stop(null);
        stock.reset();
    }

    @Override
    public void onWorldChange() {
        stop(null);
        stock.reset();
    }

    private void stop(String why) {
        if (why != null) WraithClient.get().notifications().warn("Auto Xbow", why);
        if (index >= 0) {
            Rotator.stop();
            if (switchBack.get() && startSlot >= 0 && MinecraftClient.getInstance().player != null) InvUtil.selectBack(startSlot);
        }
        index = -1;
        Carts.release(this);
    }

    private List<HotbarStock.Need> needs() {
        List<HotbarStock.Need> l = new ArrayList<>();
        if (keepCarts.get()) l.add(new HotbarStock.Need("TNT minecart", Carts::isCart, cartSlot.getInt() - 1));
        if (keepRails.get()) l.add(new HotbarStock.Need("rail", Carts::isRail, railSlot.getInt() - 1));
        return l;
    }

    @Override
    protected void onFrame(float dt) {
        stock.frame(needs(), index < 0 && !Carts.busy());
    }

    /** Your right click (use key) in game. @return true if it started an xbow (the click is taken over). */
    public boolean onRightPress() {
        if (!isEnabled() || !onClick.get() || index >= 0) return false;
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null || !Carts.isLoadedCrossbow(p.getMainHandStack())) return false;
        return start(true);
    }

    /**
     * Starts at the block you're looking at. From a crossbow right click, a spot that won't work
     * just lets the crossbow shoot as normal; from the key, it says why.
     */
    public boolean start(boolean fromClick) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || mc.currentScreen != null || index >= 0) return false;
        if (AnchorController.isRunning() || WraithClient.get().modules().get(AutoTotem.class).isBusy() || stock.busy()) return false;
        BlockHitResult hit = Interact.crosshair();
        if (hit == null) return false;
        BlockState hs = mc.world.getBlockState(hit.getBlockPos());
        BlockPos c = hs.isReplaceable() ? hit.getBlockPos() : hit.getBlockPos().offset(hit.getSide());
        String problem = null;
        BlockPos f = null;
        if (!Carts.railFits(c) && !Carts.railAt(c)) problem = "No room for a rail there";
        else if (blastGuard.get() && Carts.blastTooHard(c, maxSelf.getFloat()))
            problem = String.format(java.util.Locale.ROOT, "Too close: the blast would take %.1f HP from you", Carts.selfBlast(c));
        else if (Carts.hotbar(Carts::isRail, railSlot.getInt() - 1) < 0) problem = "No rails in your hotbar";
        else if (Carts.hotbar(Carts::isCart, cartSlot.getInt() - 1) < 0) problem = "No TNT minecarts in your hotbar";
        else if (Carts.hotbar(Carts::isLoadedCrossbow, -1) < 0) problem = "No loaded crossbow in your hotbar";
        else if (fire.get()) {
            if (Carts.hotbar(Carts::isIgniter, -1) < 0) problem = "No flint and steel or fire charge in your hotbar";
            else if ((f = fireCellFor(c, p)) == null) problem = "No spot for the fire between you and the cart";
        }
        if (problem != null) {
            if (fromClick) return false; // your crossbow just shoots
            stop(problem);
            return true;
        }
        if (!Carts.claim(this)) return false;
        cell = c;
        fireCell = f;
        railPlan = Placements.plan(c, Blocks.RAIL, null, false, true);
        plan = new ArrayList<>();
        switch (order.get()) {
            case "Rail, fire, cart, shoot" -> plan.addAll(List.of(Step.RAIL, Step.FIRE, Step.CART, Step.SHOOT));
            case "Fire, rail, cart, shoot" -> plan.addAll(List.of(Step.FIRE, Step.RAIL, Step.CART, Step.SHOOT));
            default -> plan.addAll(List.of(Step.RAIL, Step.CART, Step.FIRE, Step.SHOOT));
        }
        if (fireCell == null) plan.remove(Step.FIRE);
        index = 0;
        stepTicks = 0;
        totalTicks = 0;
        startSlot = p.getInventory().selectedSlot;
        Rotator.configure(aimSpeed.getFloat(), 0.2f, true);
        return true;
    }

    /** Where the fire goes: Safe Anchor's shield spot for that cell, or any side of it towards you that takes a fire. */
    private static BlockPos fireCellFor(BlockPos c, ClientPlayerEntity p) {
        BlockPos s = AnchorController.shieldCellFor(c);
        if (Carts.fireFits(s)) return s;
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            BlockPos n = c.offset(d);
            if (!Carts.fireFits(n)) continue;
            double dist = Vec3d.ofCenter(n).squaredDistanceTo(p.getPos());
            if (dist < bestD && dist < Vec3d.ofCenter(c).squaredDistanceTo(p.getPos())) {
                bestD = dist;
                best = n;
            }
        }
        return best;
    }

    @Override
    protected void onPreTick() {
        if (index < 0) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.currentScreen != null) {
            stop(null);
            return;
        }
        if (++totalTicks > 60) {
            stop("Took too long, stopped");
            return;
        }
        stepTicks++;
        if (stepTicks > 20 + dev.wraith.combat.Combat.pingTicks()) {
            stop("Couldn't get the " + plan.get(index).name().toLowerCase() + " step done");
            return;
        }
        boolean done = switch (plan.get(index)) {
            case RAIL -> rail(mc);
            case CART -> cart(mc);
            case FIRE -> fire(mc);
            case SHOOT -> shoot(mc);
        };
        if (!done) return;
        index++;
        stepTicks = 0;
        Rotator.stop();
        if (index >= plan.size()) {
            stop(null);
            return;
        }
        preAim(mc); // start turning towards the next step already
    }

    private void preAim(MinecraftClient mc) {
        Vec3d pt = switch (plan.get(index)) {
            case RAIL -> railPlan != null && railPlan.hit() == null ? railPlan.aim() : null;
            case CART -> Interact.crosshairOn(cell, null) == null ? Carts.railPoint(cell) : null;
            case FIRE -> Interact.crosshairOn(fireCell.down(), Direction.UP) == null ? Interact.facePoint(fireCell.down(), Direction.UP, true) : null;
            case SHOOT -> shotPoint(mc);
        };
        if (pt != null) Rotator.aimAt(pt);
    }

    private boolean rail(MinecraftClient mc) {
        if (Carts.railAt(cell)) return true;
        if (!Carts.railFits(cell)) {
            stop("The rail spot was taken");
            return false;
        }
        BlockHitResult hit = AnchorController.crosshairInto(cell);
        if (hit == null && railPlan != null) hit = railPlan.hit();
        if (hit == null) {
            if (railPlan != null) Rotator.aimAt(railPlan.aim());
            return false;
        }
        int slot = Carts.hotbar(Carts::isRail, railSlot.getInt() - 1);
        return slot >= 0 && InvUtil.canSwitch(slot) && Interact.use(slot, hit);
    }

    private boolean cart(MinecraftClient mc) {
        if (Carts.cartIn(cell) != null) return true;
        if (!Carts.railAt(cell)) return false; // the rail shows up after its click is handled
        BlockHitResult hit = Interact.crosshairOn(cell, null);
        if (hit == null) {
            Rotator.aimAt(Carts.railPoint(cell));
            return false;
        }
        int slot = Carts.hotbar(Carts::isCart, cartSlot.getInt() - 1);
        return slot >= 0 && InvUtil.canSwitch(slot) && Interact.use(slot, hit);
    }

    private boolean fire(MinecraftClient mc) {
        if (mc.world.getBlockState(fireCell).getBlock() instanceof net.minecraft.block.AbstractFireBlock) return true;
        if (!Carts.fireFits(fireCell)) {
            stop("The fire spot was taken");
            return false;
        }
        BlockPos ground = fireCell.down();
        BlockHitResult hit = Interact.crosshairOn(ground, Direction.UP);
        if (hit == null) {
            Rotator.aimAt(Interact.facePoint(ground, Direction.UP, true));
            return false;
        }
        int slot = Carts.hotbar(Carts::isIgniter, -1);
        return slot >= 0 && InvUtil.canSwitch(slot) && Interact.use(slot, hit);
    }

    /** A point on the cart whose line from your eyes runs through the fire (or just the cart's middle without fire). */
    private Vec3d shotPoint(MinecraftClient mc) {
        TntMinecartEntity c = Carts.cartIn(cell);
        Box box = c != null ? c.getBoundingBox() : new Box(cell.getX() + 0.15, cell.getY(), cell.getZ() + 0.15, cell.getX() + 0.85, cell.getY() + 0.7, cell.getZ() + 0.85);
        Vec3d eye = mc.player.getEyePos();
        Vec3d mid = box.getCenter();
        if (fireCell == null) return mid;
        Box f = new Box(fireCell);
        double[] ys = {0.5, 0.3, 0.15, 0.7};
        for (double fy : ys) {
            Vec3d pt = new Vec3d(mid.x, box.minY + (box.maxY - box.minY) * fy, mid.z);
            if (f.raycast(eye, pt).isPresent()) return pt;
        }
        return new Vec3d(mid.x, box.minY + (box.maxY - box.minY) * 0.3, mid.z);
    }

    private boolean shoot(MinecraftClient mc) {
        TntMinecartEntity c = Carts.cartIn(cell);
        if (c == null) {
            // the server spawns the cart (your side doesn't guess it): it shows up about your ping later
            if (stepTicks > dev.wraith.combat.Combat.pingTicks() + 8) stop("The cart never showed up");
            return false;
        }
        int slot = Carts.hotbar(Carts::isLoadedCrossbow, -1);
        if (slot < 0) {
            stop("No loaded crossbow in your hotbar");
            return false;
        }
        // shoot only once your look runs into the cart (through the fire, when there is one)
        Vec3d eye = mc.player.getEyePos();
        Vec3d end = eye.add(mc.player.getRotationVector().multiply(8));
        boolean onCart = c.getBoundingBox().expand(0.05).raycast(eye, end).isPresent();
        boolean throughFire = fireCell == null || new Box(fireCell).raycast(eye, end).isPresent();
        if (!onCart || !throughFire) {
            Rotator.aimAt(shotPoint(mc));
            return false;
        }
        return InvUtil.canSwitch(slot) && Interact.useItem(slot);
    }

    @Override
    public String getSuffix() { return index >= 0 ? "Xbow" : order.get().startsWith("Fire") ? "F-R-C" : order.get().contains("fire, cart") ? "R-F-C" : "R-C-F"; }
}
