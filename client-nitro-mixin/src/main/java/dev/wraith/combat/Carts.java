package dev.wraith.combat;

import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.vehicle.TntMinecartEntity;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.List;
import java.util.function.Predicate;

/** What the cart modules share: their items, where an arrow will land, and where a rail fits. */
public final class Carts {
    private Carts() {}

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    public static boolean isRail(ItemStack s) {
        return s.isOf(Items.RAIL) || s.isOf(Items.POWERED_RAIL) || s.isOf(Items.DETECTOR_RAIL) || s.isOf(Items.ACTIVATOR_RAIL);
    }

    public static boolean isCart(ItemStack s) { return s.isOf(Items.TNT_MINECART); }

    public static boolean isIgniter(ItemStack s) { return s.isOf(Items.FLINT_AND_STEEL) || s.isOf(Items.FIRE_CHARGE); }

    public static boolean isLoadedCrossbow(ItemStack s) { return s.isOf(Items.CROSSBOW) && CrossbowItem.isCharged(s); }

    /** A bow with Flame: its arrows fly burning, and a burning arrow sets a TNT minecart off the instant it hits. */
    public static boolean hasFlame(ItemStack s) {
        for (RegistryEntry<Enchantment> e : s.getEnchantments().getEnchantments()) {
            if (e.matchesKey(Enchantments.FLAME)) return true;
        }
        return false;
    }

    /** Hotbar slot holding a matching item (the {@code prefer} slot first), or -1. */
    public static int hotbar(Predicate<ItemStack> item, int prefer) {
        ClientPlayerEntity p = mc().player;
        if (p == null) return -1;
        if (prefer >= 0 && prefer < 9 && item.test(p.getInventory().getStack(prefer))) return prefer;
        for (int i = 0; i < 9; i++) if (item.test(p.getInventory().getStack(i))) return i;
        return -1;
    }

    /** Where a flying arrow ends up: the block face it hits, and how many ticks it takes. */
    public record Landing(BlockHitResult hit, int ticks) {
        /** The cell in front of the face it hits: where a cart catches it. */
        public BlockPos cell() { return hit.getBlockPos().offset(hit.getSide()); }
    }

    /**
     * Flies an arrow forward with vanilla's own movement (it moves, then slows by 1% and drops by
     * 0.05 a tick) until it hits a block, up to {@code maxTicks}. Null if it hits nothing.
     */
    public static Landing landing(Vec3d pos, Vec3d vel, int maxTicks) {
        ClientWorld w = mc().world;
        ClientPlayerEntity p = mc().player;
        if (w == null || p == null) return null;
        for (int t = 1; t <= maxTicks; t++) {
            Vec3d next = pos.add(vel);
            BlockHitResult hit = w.raycast(new RaycastContext(pos, next, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
            if (hit.getType() == HitResult.Type.BLOCK) return new Landing(hit, t);
            pos = next;
            vel = vel.multiply(0.99).add(0, -0.05, 0);
        }
        return null;
    }

    /** A rail (and a cart on it) can go into {@code cell}: free, with solid ground under it. */
    public static boolean railFits(BlockPos cell) {
        ClientWorld w = mc().world;
        return Placements.free(cell, Blocks.RAIL) && Blocks.RAIL.getDefaultState().canPlaceAt(w, cell);
    }

    /** There's a rail in {@code cell} (any kind). */
    public static boolean railAt(BlockPos cell) { return mc().world.getBlockState(cell).getBlock() instanceof net.minecraft.block.AbstractRailBlock; }

    /** A fire can be lit in {@code cell}: it's empty, with a solid top under it to click. */
    public static boolean fireFits(BlockPos cell) {
        ClientWorld w = mc().world;
        BlockPos below = cell.down();
        return w.getBlockState(cell).isAir() && w.getBlockState(below).isSideSolidFullSquare(w, below, Direction.UP);
    }

    /** The TNT minecart sitting in {@code cell}, or null. */
    public static TntMinecartEntity cartIn(BlockPos cell) {
        List<TntMinecartEntity> l = mc().world.getEntitiesByClass(TntMinecartEntity.class, new Box(cell).expand(0.3), e -> e.isAlive());
        return l.isEmpty() ? null : l.get(0);
    }

    /** Point on the rail the cart must be clicked onto (its flat top). */
    /**
     * What a TNT minecart going off on {@code cell} would take from you, after armour: a cart
     * sitting still on its rail blows with power 4 at its feet.
     */
    public static float selfBlast(BlockPos cell) {
        var p = mc().player;
        if (p == null) return 0f;
        return ExplosionDamage.damage(p, new Vec3d(cell.getX() + 0.5, cell.getY() + 0.0625, cell.getZ() + 0.5), 4f, null);
    }

    /** A blast there hurts you more than {@code max} HP, or would take all you have. */
    public static boolean blastTooHard(BlockPos cell, float max) {
        var p = mc().player;
        if (p == null) return false;
        float d = selfBlast(cell);
        return d > max || d >= p.getHealth() + p.getAbsorptionAmount() - 0.5f;
    }

    public static Vec3d railPoint(BlockPos cell) { return new Vec3d(cell.getX() + 0.5, cell.getY() + 0.06, cell.getZ() + 0.5); }

    // ------------------------------------------------------------------ one cart run at a time

    private static Object running;

    public static boolean claim(Object who) {
        if (running != null && running != who) return false;
        running = who;
        return true;
    }

    public static void release(Object who) { if (running == who) running = null; }

    /** A cart sequence is placing or shooting right now (others wait for it). */
    public static boolean busy() { return running != null; }
}
