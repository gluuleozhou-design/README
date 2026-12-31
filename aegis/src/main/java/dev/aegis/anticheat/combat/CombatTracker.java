package dev.aegis.anticheat.combat;

import dev.aegis.anticheat.data.LaggedValue;
import dev.aegis.anticheat.movement.MovementContext;
import dev.aegis.anticheat.movement.MovementSample;
import dev.aegis.anticheat.movement.MovementTracker;
import dev.aegis.anticheat.packet.ClientAction;
import dev.aegis.anticheat.packet.ClientTick;
import dev.aegis.anticheat.packet.NmsBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * Reconstructs what a player saw when they attacked.
 *
 * <p>A client attacks from where it stood at the end of its previous tick and looks where its next movement
 * packet says, both of which are known exactly. Only the target is uncertain: the attacker sees it late, and
 * gliding between updates. So the target is looked up around the last server tick the attacker had received.
 */
public final class CombatTracker {

    /**
     * How far behind the last received tick a target can still be displayed. Players are updated every 2
     * ticks and mobs every 3, and the client spreads each update over another 3.
     */
    private static final int DISPLAY_DELAY_TICKS = 6;
    /** Forgiveness around the hitbox for rounding in transmitted positions and the last bit of gliding. */
    private static final double HITBOX_MARGIN = 0.1;
    private static final double OBSTRUCTION_MARGIN = 0.25;

    private final Player player;
    private final TargetRegistry targets;
    private final IntFunction<EntityHistory> playerHistories;
    private final LaggedValue range = new LaggedValue();

    public CombatTracker(Player player, TargetRegistry targets, IntFunction<EntityHistory> playerHistories) {
        this.player = player;
        this.targets = targets;
        this.playerHistories = playerHistories;
    }

    public List<AttackAnalysis> analyse(ClientTick tick, MovementSample movement, MovementTracker tracker, int serverTick) {
        AttributeInstance attribute = player.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        range.sample(attribute == null ? 3.0 : attribute.getValue(), serverTick, tick.ackedServerTick());
        if (tick.attacks() == 0 || movement == null || tick.ackedServerTick() < 0
            || tracker.recently(MovementContext.VEHICLE, 5)) {
            return List.of();
        }
        List<AttackAnalysis> result = new ArrayList<>(tick.attacks());
        double[] eyes = EyeHeights.possible(player, tracker);
        double[] direction = Geometry.direction(tracker.yaw(), tracker.pitch());
        for (ClientAction action : tick.actions()) {
            if (action instanceof ClientAction.Attack attack) {
                AttackAnalysis analysis = analyse(attack, movement, eyes, direction, tick.ackedServerTick(), serverTick);
                if (analysis != null) {
                    result.add(analysis);
                }
            }
        }
        return result;
    }

    private AttackAnalysis analyse(ClientAction.Attack attack, MovementSample movement, double[] eyes,
                                   double[] direction, int acked, int serverTick) {
        Entity target = NmsBridge.entityById(player.getWorld(), attack.entityId());
        // Dragons are hit through separate parts whose positions the API does not expose.
        if (target == null || target instanceof EnderDragon
            || !(target instanceof LivingEntity || target instanceof EnderCrystal)) {
            return null;
        }
        EntityHistory history = target instanceof Player
            ? playerHistories.apply(target.getEntityId())
            : targets.historyOf(target, serverTick);
        int oldest = acked - DISPLAY_DELAY_TICKS;
        if (history == null || !history.covers(oldest)) {
            return null;
        }

        double px = movement.fromX();
        double pz = movement.fromZ();
        double closest = Double.POSITIVE_INFINITY;
        double aimed = Double.POSITIVE_INFINITY;
        boolean obstructed = true;
        for (double eye : eyes) {
            double py = movement.fromY() + eye;
            Closest probe = new Closest(px, py, pz, direction);
            history.sweep(oldest, acked + 1, probe);
            closest = Math.min(closest, probe.distance);
            if (probe.alongRay != Double.POSITIVE_INFINITY) {
                aimed = Math.min(aimed, probe.alongRay);
                obstructed = obstructed && blocked(px, py, pz, direction, probe.alongRay);
            }
        }
        boolean aimedAt = aimed != Double.POSITIVE_INFINITY;
        return new AttackAnalysis(target, closest, aimedAt, aimed, aimedAt && obstructed, serverTick - acked, range.max());
    }

    private boolean blocked(double px, double py, double pz, double[] direction, double distance) {
        double length = distance - OBSTRUCTION_MARGIN;
        if (length <= 0.0) {
            return false;
        }
        RayTraceResult hit = player.getWorld().rayTraceBlocks(new Location(player.getWorld(), px, py, pz),
            new Vector(direction[0], direction[1], direction[2]), length, FluidCollisionMode.NEVER, true);
        return hit != null && hit.getHitBlock() != null;
    }

    /** Finds the closest approach to a set of boxes, both directly and along the crosshair. */
    private static final class Closest implements EntityHistory.BoxVisitor {
        private final double px;
        private final double py;
        private final double pz;
        private final double[] direction;
        private double distance = Double.POSITIVE_INFINITY;
        private double alongRay = Double.POSITIVE_INFINITY;

        private Closest(double px, double py, double pz, double[] direction) {
            this.px = px;
            this.py = py;
            this.pz = pz;
            this.direction = direction;
        }

        @Override
        public void visit(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
            distance = Math.min(distance, Geometry.distanceToBox(px, py, pz, minX, minY, minZ, maxX, maxY, maxZ));
            alongRay = Math.min(alongRay, Geometry.rayToBox(px, py, pz, direction, minX - HITBOX_MARGIN,
                minY - HITBOX_MARGIN, minZ - HITBOX_MARGIN, maxX + HITBOX_MARGIN, maxY + HITBOX_MARGIN,
                maxZ + HITBOX_MARGIN));
        }
    }
}
