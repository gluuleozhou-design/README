package dev.wraith.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.RaycastContext;

import java.util.HashMap;
import java.util.Map;

/**
 * Vanilla's explosion damage, reproduced from the world: exposure (how much of the body the blast
 * can see, vanilla's own sampling grid and collision raycasts), distance falloff, difficulty
 * scaling, armour and toughness, Resistance where it's visible, Protection and Blast Protection,
 * a raised shield facing the blast, and the knockback it gives. The formulas themselves are in
 * {@link BlastMath}.
 * <p>
 * "What if" blocks: {@code ignore} is a block that won't be there when it goes off (an anchor
 * removes itself before exploding), {@code solid} one that will be (a safe anchor's glowstone
 * shield, obsidian that's about to go down). Exposure is cached for the tick, since the same
 * body and blast get asked about several times while options are weighed.
 */
public final class ExplosionDamage {
    public static final float CRYSTAL = BlastMath.CRYSTAL, ANCHOR = BlastMath.ANCHOR;

    private ExplosionDamage() {}

    // ------------------------------------------------------------------ exposure

    private record Key(int cx, int cy, int cz, int bx, int by, int bz, int bw, int bh, long ignore, long solid, boolean fast) {}

    private static final Map<Key, Float> CACHE = new HashMap<>();
    private static long cacheTime = Long.MIN_VALUE;
    private static Object cacheWorld;
    private static final double[] FAST_XZ = {0.15, 0.85}, FAST_Y = {0.08, 0.5, 0.92};

    private static Map<Key, Float> cache() {
        MinecraftClient mc = MinecraftClient.getInstance();
        long t = mc.world.getTime();
        if (t != cacheTime || mc.world != cacheWorld || CACHE.size() > 8192) {
            CACHE.clear();
            cacheTime = t;
            cacheWorld = mc.world;
        }
        return CACHE;
    }

    private static Key key(Vec3d c, Box b, BlockPos ignore, BlockPos solid, boolean fast) {
        return new Key((int) Math.round(c.x * 16), (int) Math.round(c.y * 16), (int) Math.round(c.z * 16),
                (int) Math.round(b.minX * 32), (int) Math.round(b.minY * 32), (int) Math.round(b.minZ * 32),
                (int) Math.round((b.maxX - b.minX) * 32), (int) Math.round((b.maxY - b.minY) * 32),
                ignore == null ? Long.MIN_VALUE : ignore.asLong(), solid == null ? Long.MIN_VALUE : solid.asLong(), fast);
    }

    /** Fraction of {@code box} the explosion at {@code center} can see (vanilla's sampling grid). */
    public static float exposure(Vec3d center, Box box, BlockPos ignore) { return exposure(center, box, ignore, null); }

    /** Same, with {@code solid} counted as a full block (it will be there when it goes off). */
    public static float exposure(Vec3d center, Box box, BlockPos ignore, BlockPos solid) {
        Map<Key, Float> c = cache();
        Key k = key(center, box, ignore, solid, false);
        Float known = c.get(k);
        if (known != null) return known;
        float e = sample(center, box, ignore, solid);
        c.put(k, e);
        return e;
    }

    private static float sample(Vec3d center, Box box, BlockPos ignore, BlockPos solid) {
        MinecraftClient mc = MinecraftClient.getInstance();
        double dx = 1.0 / ((box.maxX - box.minX) * 2.0 + 1.0);
        double dy = 1.0 / ((box.maxY - box.minY) * 2.0 + 1.0);
        double dz = 1.0 / ((box.maxZ - box.minZ) * 2.0 + 1.0);
        double ox = (1.0 - Math.floor(1.0 / dx) * dx) / 2.0;
        double oz = (1.0 - Math.floor(1.0 / dz) * dz) / 2.0;
        if (dx < 0 || dy < 0 || dz < 0) return 0f;
        Box shield = solid == null ? null : new Box(solid).expand(-1.0e-4);
        int seen = 0, total = 0;
        for (double x = 0; x <= 1.0; x += dx) {
            for (double y = 0; y <= 1.0; y += dy) {
                for (double z = 0; z <= 1.0; z += dz) {
                    Vec3d p = new Vec3d(MathHelper.lerp(x, box.minX, box.maxX) + ox, MathHelper.lerp(y, box.minY, box.maxY),
                            MathHelper.lerp(z, box.minZ, box.maxZ) + oz);
                    if (sees(mc, p, center, ignore, shield)) seen++;
                    total++;
                }
            }
        }
        return total == 0 ? 0f : (float) seen / total;
    }

    private static boolean sees(MinecraftClient mc, Vec3d from, Vec3d center, BlockPos ignore, Box shield) {
        BlockHitResult r = mc.world.raycast(new RaycastContext(from, center, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
        if (r.getType() != HitResult.Type.MISS && (ignore == null || !r.getBlockPos().equals(ignore))) return false;
        return shield == null || (!shield.contains(from) && shield.raycast(from, center).isEmpty());
    }

    /** A coarse exposure (12 rays instead of ~45), for scanning many spots at once (where to stand). */
    public static float exposureFast(Vec3d center, Box box, BlockPos ignore) {
        Map<Key, Float> c = cache();
        Key k = key(center, box, ignore, null, true);
        Float known = c.get(k);
        if (known != null) return known;
        MinecraftClient mc = MinecraftClient.getInstance();
        int seen = 0, total = 0;
        for (double x : FAST_XZ) {
            for (double y : FAST_Y) {
                for (double z : FAST_XZ) {
                    Vec3d p = new Vec3d(MathHelper.lerp(x, box.minX, box.maxX), MathHelper.lerp(y, box.minY, box.maxY), MathHelper.lerp(z, box.minZ, box.maxZ));
                    if (sees(mc, p, center, ignore, null)) seen++;
                    total++;
                }
            }
        }
        float e = (float) seen / total;
        c.put(k, e);
        return e;
    }

    // ------------------------------------------------------------------ damage

    /** {@code e}'s hitbox moved to {@code feet}. */
    public static Box boxAt(LivingEntity e, Vec3d feet) { return e.getBoundingBox().offset(feet.subtract(e.getPos())); }

    /** Raw damage before scaling and armour, for feet at {@code feet} and hitbox {@code box}. */
    public static float raw(Vec3d center, float power, Vec3d feet, Box box, BlockPos ignore) { return raw(center, power, feet, box, ignore, null); }

    public static float raw(Vec3d center, float power, Vec3d feet, Box box, BlockPos ignore, BlockPos solid) {
        double dist = Math.sqrt(feet.squaredDistanceTo(center));
        if (dist > power * 2.0) return 0f;
        return BlastMath.raw(dist, exposure(center, box, ignore, solid), power);
    }

    /** Damage {@code e} would take at its server position, after every reduction. */
    public static float damage(LivingEntity e, Vec3d center, float power, BlockPos ignore) {
        Vec3d feet = Combat.serverPos(e);
        return armour(e, scaled(raw(center, power, feet, boxAt(e, feet), ignore)));
    }

    /** Same, for a predicted position. */
    public static float damageAt(LivingEntity e, Vec3d feet, Vec3d center, float power, BlockPos ignore) {
        return damageAt(e, feet, center, power, ignore, null);
    }

    public static float damageAt(LivingEntity e, Vec3d feet, Vec3d center, float power, BlockPos ignore, BlockPos solid) {
        return armour(e, scaled(raw(center, power, feet, boxAt(e, feet), ignore, solid)));
    }

    /**
     * Raw blast damage after difficulty scaling, before armour: the number the game compares
     * against the last hit during damage immunity (a hit only lands for the part above it).
     */
    public static float rawAt(LivingEntity e, Vec3d feet, Vec3d center, float power, BlockPos ignore) {
        return rawAt(e, feet, center, power, ignore, null);
    }

    public static float rawAt(LivingEntity e, Vec3d feet, Vec3d center, float power, BlockPos ignore, BlockPos solid) {
        return scaled(raw(center, power, feet, boxAt(e, feet), ignore, solid));
    }

    /** Coarse damage (fast exposure), for weighing many spots. */
    public static float damageFast(LivingEntity e, Vec3d feet, Vec3d center, float power) {
        double dist = feet.distanceTo(center);
        if (dist > power * 2.0) return 0f;
        return armour(e, scaled(BlastMath.raw(dist, exposureFast(center, boxAt(e, feet), null), power)));
    }

    private static int difficulty() {
        Difficulty d = MinecraftClient.getInstance().world.getDifficulty();
        return d == Difficulty.PEACEFUL ? 0 : d == Difficulty.EASY ? 1 : d == Difficulty.HARD ? 3 : 2;
    }

    /** Difficulty scaling explosions get (before armour). */
    public static float scaled(float dmg) { return BlastMath.scale(dmg, difficulty()); }

    /** Armour, toughness, Resistance and Protection/Blast Protection applied to an already scaled blast hit. */
    public static float armour(LivingEntity e, float dmg) {
        if (dmg <= 0f) return 0f;
        StatusEffectInstance res = e.getStatusEffect(StatusEffects.RESISTANCE); // only visible on yourself
        return BlastMath.reduce(dmg, armorPoints(e), toughness(e), res == null ? -1 : res.getAmplifier(), epf(e));
    }

    /** Explosion protection points: Protection 1 and Blast Protection 2 per level, every piece (capped at 20 when used). */
    public static int epf(LivingEntity e) {
        int epf = 0;
        for (ItemStack s : e.getArmorItems()) {
            epf += Mace.level(s, Enchantments.PROTECTION) + 2 * Mace.level(s, Enchantments.BLAST_PROTECTION);
        }
        return epf;
    }

    /** Armour points: the synced attribute, or read off the armour they wear if the server sent none. */
    public static float armorPoints(LivingEntity e) {
        float a = e.getArmor();
        if (a > 0f) return a;
        float sum = 0f;
        for (ItemStack s : e.getArmorItems()) sum += pieceArmor(s)[0];
        return sum;
    }

    public static float toughness(LivingEntity e) {
        float t = (float) e.getAttributeValue(EntityAttributes.ARMOR_TOUGHNESS);
        if (t > 0f || e.getArmor() > 0) return t;
        float sum = 0f;
        for (ItemStack s : e.getArmorItems()) sum += pieceArmor(s)[1];
        return sum;
    }

    /** {armour, toughness} of a vanilla armour piece. */
    private static float[] pieceArmor(ItemStack s) {
        if (s.isOf(Items.NETHERITE_CHESTPLATE)) return new float[]{8, 3};
        if (s.isOf(Items.NETHERITE_LEGGINGS)) return new float[]{6, 3};
        if (s.isOf(Items.NETHERITE_HELMET) || s.isOf(Items.NETHERITE_BOOTS)) return new float[]{3, 3};
        if (s.isOf(Items.DIAMOND_CHESTPLATE)) return new float[]{8, 2};
        if (s.isOf(Items.DIAMOND_LEGGINGS)) return new float[]{6, 2};
        if (s.isOf(Items.DIAMOND_HELMET) || s.isOf(Items.DIAMOND_BOOTS)) return new float[]{3, 2};
        if (s.isOf(Items.IRON_CHESTPLATE)) return new float[]{6, 0};
        if (s.isOf(Items.IRON_LEGGINGS)) return new float[]{5, 0};
        if (s.isOf(Items.IRON_HELMET) || s.isOf(Items.IRON_BOOTS) || s.isOf(Items.TURTLE_HELMET)) return new float[]{2, 0};
        return new float[]{0, 0};
    }

    private static boolean netherite(ItemStack s) {
        return s.isOf(Items.NETHERITE_HELMET) || s.isOf(Items.NETHERITE_CHESTPLATE) || s.isOf(Items.NETHERITE_LEGGINGS) || s.isOf(Items.NETHERITE_BOOTS);
    }

    // ------------------------------------------------------------------ knockback, shields, totems

    /** Explosion knockback resistance from Blast Protection: 15% per level, per piece, up to 100%. */
    public static float explosionKbRes(LivingEntity e) {
        float r = 0f;
        for (ItemStack s : e.getArmorItems()) r += 0.15f * Mace.level(s, Enchantments.BLAST_PROTECTION);
        return Math.min(1f, r);
    }

    /** Knockback resistance against hits: netherite gives 10% a piece. */
    public static float meleeKbRes(LivingEntity e) {
        float r = 0f;
        for (ItemStack s : e.getArmorItems()) if (netherite(s)) r += 0.1f;
        return Math.min(1f, r);
    }

    /** The velocity a blast at {@code center} adds to {@code e} standing at {@code feet} (towards their eyes). */
    public static Vec3d knockback(LivingEntity e, Vec3d feet, Vec3d center, float power, BlockPos ignore) {
        double dist = feet.distanceTo(center);
        if (dist > power * 2.0) return Vec3d.ZERO;
        double s = BlastMath.knock(dist, exposure(center, boxAt(e, feet), ignore, null), power, explosionKbRes(e));
        if (s <= 1.0e-4) return Vec3d.ZERO;
        Vec3d dir = feet.add(0, e.getStandingEyeHeight(), 0).subtract(center);
        double len = dir.length();
        return len < 1.0e-5 ? Vec3d.ZERO : dir.multiply(s / len);
    }

    /**
     * A raised shield (up for 5+ ticks) stops a blast completely when the blast is in front of
     * where they face (vanilla blockedByShield: the flat direction from the blast to them, against
     * their head's facing).
     */
    public static boolean shielded(LivingEntity e, Vec3d center) {
        ItemStack s = e.getBlockingItem();
        if (s == null || !s.isOf(Items.SHIELD)) return false;
        Vec3d at = Combat.serverPos(e);
        double tx = at.x - center.x, tz = at.z - center.z;
        double len = Math.sqrt(tx * tx + tz * tz);
        if (len < 1.0e-5) return false;
        float yaw = e.getHeadYaw() * MathHelper.RADIANS_PER_DEGREE;
        return (tx / len) * -MathHelper.sin(yaw) + (tz / len) * MathHelper.cos(yaw) < 0.0;
    }

    /** A totem in either hand (vanilla tries the main hand first). */
    public static boolean holdsTotem(LivingEntity e) {
        return InvUtil.isTotem(e.getOffHandStack()) || InvUtil.isTotem(e.getMainHandStack());
    }

    /** Health including absorption. */
    public static float health(LivingEntity e) { return e.getHealth() + e.getAbsorptionAmount(); }

    /** Explosion centre of a crystal sitting on {@code base}. */
    public static Vec3d crystalCenter(BlockPos base) { return new Vec3d(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5); }
}
