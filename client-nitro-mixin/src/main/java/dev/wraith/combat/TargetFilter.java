package dev.wraith.combat;

import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/** Shared "what can I hit" settings and the target search behind them. */
public final class TargetFilter {
    public final BooleanSetting players = new BooleanSetting("Players", "Target other players", true);
    public final BooleanSetting hostiles;
    public final BooleanSetting passives = new BooleanSetting("Passive mobs", "Target animals and villagers", false);
    public final BooleanSetting invisibles = new BooleanSetting("Invisible", "Target entities that are invisible", false);
    public final BooleanSetting teammates = new BooleanSetting("Ignore teammates", "Skip players on your scoreboard team that you can't hurt anyway (friendly fire off)", true);
    public final BooleanSetting creative = new BooleanSetting("Ignore creative", "Skip players in creative mode", true);
    public final ModeSetting priority = new ModeSetting("Priority", "Which target wins when several are valid", "Angle", "Angle", "Distance", "Health");

    public TargetFilter() { this(false); }

    /** @param mobs whether hostile mobs are targeted by default */
    public TargetFilter(boolean mobs) {
        hostiles = new BooleanSetting("Hostile mobs", "Target monsters", mobs);
    }

    public List<Setting<?>> settings() {
        return List.of(players, hostiles, passives, invisibles, teammates, creative, priority);
    }

    /** Why players were skipped recently (for Diagnostics). Reset once a second. */
    public static final java.util.Map<String, Integer> SKIPPED = new java.util.concurrent.ConcurrentHashMap<>();
    private static long skippedSince;

    private static boolean skip(String why) {
        long now = System.currentTimeMillis();
        if (now - skippedSince > 1000) {
            SKIPPED.clear();
            skippedSince = now;
        }
        SKIPPED.merge(why, 1, Integer::sum);
        return false;
    }

    /**
     * Real teammates only: same scoreboard team AND that team has friendly fire off. Lots of
     * servers put everyone into scoreboard teams just for name colours and tab sorting (often
     * the same team for everyone with the same rank); treating those as teammates made every
     * player untargetable there, so the fighting modules seemed to do nothing at all.
     */
    private static boolean realTeammate(ClientPlayerEntity self, PlayerEntity other) {
        var mine = self.getScoreboardTeam();
        if (mine == null || !self.isTeammate(other) || mine.isFriendlyFireAllowed()) return false;
        // A team holding most of the server is a name-colour/rank team, not a side in a fight
        // (servers often send those with friendly fire "off"): everyone on it stays targetable.
        var nh = MinecraftClient.getInstance().getNetworkHandler();
        int online = nh == null ? 0 : nh.getPlayerList().size();
        int size = mine.getPlayerList().size();
        return !(size > 4 && online > 0 && size * 10 >= online * 6);
    }

    public boolean valid(Entity e) {
        ClientPlayerEntity self = MinecraftClient.getInstance().player;
        if (self == null || e == self || !(e instanceof LivingEntity le) || !le.isAlive() || le.getHealth() <= 0f) return false;
        if (e.isRemoved() || e.getWorld() != MinecraftClient.getInstance().world) return false; // left over from another world/server
        if (e.isSpectator()) return false;
        if (e.isInvisible() && !invisibles.get()) return false;
        if (e instanceof PlayerEntity pl) {
            if (!players.get()) return skip("Players off");
            if (e.isInvisible() && !invisibles.get()) return skip("invisible");
            if (creative.get() && pl.isCreative()) return skip("creative");
            if (teammates.get() && realTeammate(self, pl)) return skip("teammate");
            return true;
        }
        if (e instanceof Monster) return hostiles.get();
        if (e instanceof PassiveEntity) return passives.get();
        return false;
    }

    /**
     * Best target within {@code range} (to the hitbox) and {@code fov} degrees of the camera.
     * Targets behind blocks are skipped unless {@code throughWalls}.
     */
    public LivingEntity best(double range, float fov, boolean throughWalls, String aim) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null) return null;
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (!valid(e)) continue;
            double dist = Combat.reachTo(e);
            if (dist > range) continue;
            Vec3d pt = Combat.aimPoint(e, aim);
            double angle = Rotator.angleTo(pt);
            if (angle > fov / 2f) continue;
            if (!throughWalls && !Combat.canSee(pt) && !Combat.canSee(e.getBoundingBox().getCenter())) continue;
            double score = switch (priority.get()) {
                case "Distance" -> dist;
                case "Health" -> ((LivingEntity) e).getHealth();
                default -> angle;
            };
            double unit = priority.is("Distance") ? 1 : priority.is("Health") ? 2 : 6;
            score += dev.wraith.model.Priority.bias((LivingEntity) e) * unit; // who the active model goes for first
            if (score < bestScore) {
                bestScore = score;
                best = (LivingEntity) e;
            }
        }
        return best;
    }
}
