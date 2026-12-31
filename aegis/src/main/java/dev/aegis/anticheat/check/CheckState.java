package dev.aegis.anticheat.check;

/** What one check remembers about one player. Checks that need more extend it. */
public class CheckState {

    private double evidence;
    private int evidenceTick;

    private int violations;
    private long lastFlagMillis;

    /**
     * Adds evidence and says whether it is now enough for a flag.
     *
     * <p>Evidence fades with time, so rare oddities never add up. A flag uses the evidence up, which means
     * every flag stands for a complete, new set of observations.
     */
    boolean accumulate(double amount, int tick, CheckSettings settings) {
        evidence = Math.max(0.0, evidence - settings.evidenceDecay() * (tick - evidenceTick)) + amount;
        evidenceTick = tick;
        if (evidence + 1.0E-9 < settings.evidence()) {
            return false;
        }
        evidence = 0.0;
        return true;
    }

    /** Raises the violation level by one after applying the decay since the last flag. */
    public int recordViolation(long nowMillis, int decaySeconds) {
        violations = violations(nowMillis, decaySeconds) + 1;
        lastFlagMillis = nowMillis;
        return violations;
    }

    /** Current violation level. Decay is worked out when asked for, so no task has to run for it. */
    public int violations(long nowMillis, int decaySeconds) {
        long steps = (nowMillis - lastFlagMillis) / (decaySeconds * 1000L);
        return (int) Math.max(0L, violations - steps);
    }
}
