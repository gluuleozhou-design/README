package dev.wraith.combat;

import dev.wraith.WraithClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;

/**
 * Keeps score of one melee fight for a fight report: swings, the ones that landed (their hurt flash
 * starting shortly after your swing), crits, your longest combo (hits in a row before they hit you
 * back) and how the fight ended. Read only: it watches, it never acts.
 */
public final class MeleeLog {
    private static final int LAND_WINDOW = 8; // ticks from your swing to their hurt flash, lag included

    private PlayerEntity foe;
    private String foeName = "";
    private long start, lastAction;
    private int tick, swingTick = -100, swings, landed, crits, taken, combo, bestCombo, foePrev, myPrev;
    private boolean pendingCrit;

    /** The player you're fighting now (anyone else, or null, is ignored). A new one ends the old fight. */
    public void track(Entity e) {
        if (!(e instanceof PlayerEntity pl) || pl == foe) return;
        if (foe != null) end(false, true);
        foe = pl;
        foeName = pl.getName().getString();
        start = lastAction = System.currentTimeMillis();
        swings = landed = crits = taken = combo = bestCombo = 0;
        foePrev = pl.hurtTime;
        swingTick = -100;
    }

    /** A swing went out at {@code at}. */
    public void swing(ClientPlayerEntity me, Entity at) {
        track(at);
        if (at != foe) return;
        swings++;
        swingTick = tick;
        pendingCrit = me.fallDistance > 0f && !me.isOnGround() && !me.isClimbing() && !me.isTouchingWater() && !me.hasVehicle();
        lastAction = System.currentTimeMillis();
    }

    /** Every tick, while the module runs. {@code report}: whether the module wants the note. */
    public void tick(ClientPlayerEntity me, boolean report) {
        tick++;
        if (foe == null || me == null) return;
        int fh = foe.hurtTime, mh = me.hurtTime;
        if (fh > foePrev && foePrev == 0 && tick - swingTick <= LAND_WINDOW) {
            landed++;
            if (pendingCrit) crits++;
            pendingCrit = false;
            swingTick = -100; // one swing, one hit
            bestCombo = Math.max(bestCombo, ++combo);
        }
        if (mh > myPrev && myPrev == 0) {
            taken++;
            combo = 0;
        }
        foePrev = fh;
        myPrev = mh;
        if (foe.isRemoved() || !foe.isAlive() || foe.getHealth() <= 0f) {
            end(!foe.isRemoved() || foe.getHealth() <= 0f, report);
        } else if (System.currentTimeMillis() - lastAction > 8000 || foe.squaredDistanceTo(me) > 32 * 32) {
            end(false, report);
        }
    }

    /** The fight is over (the module turned off, say). */
    public void end(boolean down, boolean report) {
        PlayerEntity was = foe;
        foe = null;
        if (!report || was == null) return;
        long ms = System.currentTimeMillis() - start;
        if (ms < 3000 || landed + taken < 3) return; // nothing that was a fight
        StringBuilder b = new StringBuilder();
        b.append(landed).append('/').append(swings).append(" hits");
        if (crits > 0) b.append(" · ").append(crits).append(crits == 1 ? " crit" : " crits");
        b.append(" · best combo ").append(bestCombo);
        b.append(" · took ").append(taken);
        b.append(" · ").append(ms / 1000).append(" s");
        b.append(down ? " · down" : " · disengaged");
        WraithClient.get().notifications().info("Fight with " + foeName, b.toString());
    }

    /** A new world: drop the fight without a note. */
    public void reset() { foe = null; }
}
