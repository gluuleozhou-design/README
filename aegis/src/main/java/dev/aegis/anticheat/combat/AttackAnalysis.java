package dev.aegis.anticheat.combat;

import org.bukkit.entity.Entity;

/**
 * One attack, measured against every place its target could have been on the attacker's screen.
 *
 * @param target          the attacked entity
 * @param distance        closest the attacker's eyes were to the target's hitbox
 * @param aimedAt         whether the crosshair met the target's hitbox, with a small margin
 * @param aimDistance     distance along the crosshair to the hitbox, or infinity when it missed
 * @param obstructed      whether every line of sight that met the target was blocked by something solid
 * @param rewindTicks     how many server ticks back the target was looked up
 * @param range           the attacker's entity interaction range
 */
public record AttackAnalysis(Entity target, double distance, boolean aimedAt, double aimDistance,
                             boolean obstructed, int rewindTicks, double range) {
}
