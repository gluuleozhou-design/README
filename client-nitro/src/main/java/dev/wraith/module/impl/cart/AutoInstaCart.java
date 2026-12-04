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
import dev.wraith.module.impl.combat.AutoTotem;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.BowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Insta cart, as you'd do it with your own keys: shoot a Flame bow at the ground close by and,
 * while the burning arrow is still in the air, a rail goes down where it will land (your rail
 * slot's number key, right click) and a TNT minecart onto the rail (your cart slot's number key,
 * right click). The arrow hits the cart and it goes off at once.
 * <p>
 * It knows a shot is meant for a cart from where the arrow will land: within Range of you, on
 * ground a rail can sit on. Where it lands is worked out from how far you drew the bow and where
 * you aimed, with vanilla's arrow physics, the moment you let go (before the server even sends
 * the arrow back). The camera turns onto the spot if your crosshair isn't already on it.
 * <p>
 * Carts (and rails) are kept in your hotbar: when there are none it moves some in from your
 * inventory with your inventory and number keys, into your chosen slot or an empty one.
 */
public final class AutoInstaCart extends Module {
    public final NumberSetting range = add(new NumberSetting("Range", "A shot landing this close to you is meant for a cart", 7, 2, 12, 0.5).suffix(" blocks"));
    public final BooleanSetting flameOnly = add(new BooleanSetting("Flame bows only", "Only shots from a bow with Flame (the arrow has to be burning to set the cart off)", true));
    public final NumberSetting cartSlot = add(new NumberSetting("Cart slot", "Hotbar slot you keep TNT minecarts in (0 = any empty slot)", 0, 0, 9, 1));
    public final NumberSetting railSlot = add(new NumberSetting("Rail slot", "Hotbar slot you keep rails in (0 = any empty slot)", 0, 0, 9, 1));
    public final BooleanSetting keepCarts = add(new BooleanSetting("Keep carts in hotbar", "No TNT minecart in your hotbar: move some in from your inventory", true));
    public final BooleanSetting keepRails = add(new BooleanSetting("Keep rails in hotbar", "No rails in your hotbar: move some in from your inventory", true));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How fast the camera turns onto the spot when your crosshair isn't on it", 170, 60, 210, 5));
    public final BooleanSetting backToBow = add(new BooleanSetting("Back to your bow", "Switch back to the bow afterwards", true));
    public final BooleanSetting blastGuard = nitro(new BooleanSetting("Blast guard",
            "Skip a cart whose blast would hurt you too much where you stand (never one that would kill you)", true));
    public final NumberSetting maxSelf = nitro(new NumberSetting("Max self damage", "Most a cart's blast may take from you", 8, 1, 20, 1).suffix(" HP")
            .visibleWhen(blastGuard::get));

    private enum Step { IDLE, RAIL, CART }

    private Step step = Step.IDLE;
    private BlockPos cell;
    private Placements.Plan railPlan;
    private int bowSlot = -1, stepTicks, budget, drawTicks;
    private boolean wasDrawing;
    private ItemStack drawnBow = ItemStack.EMPTY;
    private final HotbarStock stock = new HotbarStock();

    public AutoInstaCart() {
        super("Auto Insta Cart", "Shoot a Flame bow close by: rail and TNT cart go down before the arrow lands", Category.COMBAT);
        icon(Icon.CART);
        sections(Section.CART);
        inline(range);
    }

    public boolean isRunning() { return isEnabled() && step != Step.IDLE; }

    public boolean blocksInput() { return isEnabled() && stock.blocksInput(); }

    public boolean stocking() { return isEnabled() && stock.busy(); }

    @Override
    protected void onDisable() {
        stop();
        stock.reset();
    }

    @Override
    public void onWorldChange() {
        stop();
        stock.reset();
        wasDrawing = false;
    }

    private void stop() {
        if (step != Step.IDLE) Rotator.stop();
        step = Step.IDLE;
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
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return;
        boolean drawing = p.isUsingItem() && p.getActiveItem().getItem() instanceof BowItem;
        stock.frame(needs(), step == Step.IDLE && !drawing && !Carts.busy());
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || mc.interactionManager == null) return;

        // watch your bow: the tick you let go is the shot
        boolean drawing = p.isUsingItem() && p.getActiveItem().getItem() instanceof BowItem;
        if (drawing) {
            drawTicks = p.getItemUseTime();
            drawnBow = p.getActiveItem().copy();
            bowSlot = p.getInventory().selectedSlot;
        } else if (wasDrawing && step == Step.IDLE && mc.currentScreen == null
                && p.getInventory().selectedSlot == bowSlot && p.getMainHandStack().getItem() instanceof BowItem) {
            onShot(p); // let go with the bow still in hand: it shot (switching away cancels a draw without shooting)
        }
        wasDrawing = drawing;

        if (step == Step.IDLE) return;
        if (mc.currentScreen != null || stock.busy()) {
            stop();
            return;
        }
        stepTicks++;
        if (--budget < 0) { // the arrow's down by now: too late for this one
            stop();
            return;
        }
        switch (step) {
            case RAIL -> rail(mc);
            case CART -> cart(mc);
            default -> { }
        }
    }

    private void onShot(ClientPlayerEntity p) {
        float pull = BowItem.getPullProgress(drawTicks);
        if (pull < 0.1f) return; // vanilla doesn't shoot below this
        if (flameOnly.get() && !Carts.hasFlame(drawnBow)) return;
        if (!p.isCreative() && p.getProjectileType(drawnBow).isEmpty()) return; // no arrows
        WraithClient w = WraithClient.get();
        if (AnchorController.isRunning() || w.modules().get(AutoTotem.class).isBusy() || !Carts.claim(this)) {
            Carts.release(this);
            return;
        }
        // the arrow vanilla is about to shoot: from just under your eyes, along your look, at the
        // bow's pull speed, carrying your own movement
        Vec3d vel = p.getRotationVector().multiply(pull * 3.0);
        Vec3d mv = p.getMovement();
        vel = vel.add(mv.x, p.isOnGround() ? 0 : mv.y, mv.z);
        Vec3d from = new Vec3d(p.getX(), p.getEyeY() - 0.1, p.getZ());
        Carts.Landing land = Carts.landing(from, vel, 60);
        if (land == null) {
            Carts.release(this);
            return;
        }
        BlockPos c = land.cell();
        if (Vec3d.ofCenter(c).distanceTo(p.getPos()) > range.get() || !Carts.railFits(c)) {
            Carts.release(this);
            return; // not a cart shot
        }
        if (blastGuard.get() && Carts.blastTooHard(c, maxSelf.getFloat())) {
            WraithClient.get().notifications().warn("Auto Insta Cart",
                    String.format(java.util.Locale.ROOT, "Skipped: that cart would take %.1f HP from you", Carts.selfBlast(c)));
            Carts.release(this);
            return;
        }
        Placements.Plan plan = Placements.plan(c, Blocks.RAIL, null, false, false);
        int rail = Carts.hotbar(Carts::isRail, railSlot.getInt() - 1), cart = Carts.hotbar(Carts::isCart, cartSlot.getInt() - 1);
        if (rail < 0 || cart < 0) {
            WraithClient.get().notifications().warn("Auto Insta Cart", rail < 0 ? "No rails in your hotbar" : "No TNT minecarts in your hotbar");
            Carts.release(this);
            return;
        }
        if (plan == null && AnchorController.crosshairInto(c) == null) {
            Carts.release(this);
            return; // out of reach
        }
        cell = c;
        railPlan = plan;
        budget = Math.max(3, land.ticks() + 3);
        stepTicks = 0;
        step = Step.RAIL;
        Rotator.configure(aimSpeed.getFloat(), 0.15f, true);
        rail(MinecraftClient.getInstance()); // the tick right after the shot: no time to lose
    }

    private void rail(MinecraftClient mc) {
        if (Carts.railAt(cell)) {
            step = Step.CART; // already there
            stepTicks = 0;
            return;
        }
        if (!Carts.railFits(cell)) {
            stop();
            return;
        }
        BlockHitResult hit = AnchorController.crosshairInto(cell);
        if (hit == null && railPlan != null) hit = railPlan.hit();
        if (hit == null) {
            if (railPlan != null) Rotator.aimAt(railPlan.aim());
            return;
        }
        int slot = Carts.hotbar(Carts::isRail, railSlot.getInt() - 1);
        if (slot < 0 || !InvUtil.canSwitch(slot) || !Interact.use(slot, hit)) return;
        step = Step.CART;
        stepTicks = 0;
        Rotator.aimAt(Carts.railPoint(cell)); // start turning onto the rail for the cart
    }

    private void cart(MinecraftClient mc) {
        if (!Carts.railAt(cell)) {
            if (stepTicks > 4) stop(); // the rail never went down
            return;
        }
        BlockHitResult hit = Interact.crosshairOn(cell, null);
        if (hit == null) {
            Rotator.aimAt(Carts.railPoint(cell));
            return;
        }
        int slot = Carts.hotbar(Carts::isCart, cartSlot.getInt() - 1);
        if (slot < 0) {
            stop();
            return;
        }
        if (!InvUtil.canSwitch(slot) || !Interact.use(slot, hit)) return;
        if (backToBow.get() && bowSlot >= 0) InvUtil.selectBack(bowSlot); // next tick
        Rotator.stop();
        step = Step.IDLE;
        Carts.release(this);
    }

    @Override
    public String getSuffix() { return step == Step.IDLE ? null : "Carting"; }
}
