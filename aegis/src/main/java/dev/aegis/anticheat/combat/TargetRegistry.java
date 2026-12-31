package dev.aegis.anticheat.combat;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.bukkit.entity.Entity;

/**
 * Position history for entities other than players.
 *
 * <p>Recording every mob on the server would be wasteful, so an entity is recorded only from its first hit
 * until it has been left alone for a while. That first hit is therefore not judged for reach or aim.
 */
public final class TargetRegistry {

    private static final int FORGET_AFTER_TICKS = 200;

    private final Map<Integer, Tracked> tracked = new HashMap<>();

    private static final class Tracked {
        private final Entity entity;
        private final EntityHistory history = new EntityHistory();
        private int lastAttackTick;

        private Tracked(Entity entity) {
            this.entity = entity;
        }
    }

    /** Returns the entity's history, starting one now if there is none. */
    EntityHistory historyOf(Entity entity, int serverTick) {
        Tracked found = tracked.get(entity.getEntityId());
        if (found == null) {
            found = new Tracked(entity);
            found.history.record(serverTick, entity.getBoundingBox());
            tracked.put(entity.getEntityId(), found);
        }
        found.lastAttackTick = serverTick;
        return found.history;
    }

    public void recordAll(int serverTick) {
        if (tracked.isEmpty()) {
            return;
        }
        for (Iterator<Tracked> it = tracked.values().iterator(); it.hasNext(); ) {
            Tracked target = it.next();
            if (!target.entity.isValid() || serverTick - target.lastAttackTick > FORGET_AFTER_TICKS) {
                it.remove();
            } else {
                target.history.record(serverTick, target.entity.getBoundingBox());
            }
        }
    }

    public void clear() {
        tracked.clear();
    }

    public int size() {
        return tracked.size();
    }
}
