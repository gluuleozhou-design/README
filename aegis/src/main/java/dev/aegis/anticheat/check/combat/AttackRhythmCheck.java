package dev.aegis.anticheat.check.combat;

import static dev.aegis.anticheat.check.Text.format;

import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.CheckInfo;
import dev.aegis.anticheat.check.CheckSettings;
import dev.aegis.anticheat.check.CheckState;
import dev.aegis.anticheat.check.TickContext;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;

/**
 * Attacking with a machine's regularity.
 *
 * <p><b>Detects:</b> a long run of attacks whose gaps, counted in the client's own ticks, hardly vary. Registered
 * twice: for fast clicking, and for slow attacks that always land the moment the weapon is ready again.
 *
 * <p><b>Looks similar but is legitimate:</b> steady human clicking, which still varies by a tick or more now and
 * then; holding the button on a block, which attacks nothing.
 *
 * <p><b>Handled by:</b> counting only attacks on entities, measuring in client ticks so lag cannot even out or
 * distort the gaps, and starting over whenever the player pauses. Clickers that randomise their timing are
 * not caught.
 */
public final class AttackRhythmCheck extends Check<AttackRhythmCheck.State> {

    /** Gaps up to this long count as clicking, longer ones as waiting for the weapon. */
    private static final int LONGEST_CLICK_GAP = 5;
    private static final int LONGEST_COOLDOWN_GAP = 40;

    private final boolean clicking;
    private double maxDeviation;
    private int window;

    private AttackRhythmCheck(CheckInfo info, boolean clicking) {
        super(info);
        this.clicking = clicking;
    }

    public static AttackRhythmCheck clicking() {
        return new AttackRhythmCheck(new CheckInfo("autoclicker-rhythm", "AutoClicker", "(Rhythm)", CheckCategory.COMBAT,
            "Clicking entities at a perfectly even pace"), true);
    }

    public static AttackRhythmCheck cooldown() {
        return new AttackRhythmCheck(new CheckInfo("attack-timing", "AttackTiming", null, CheckCategory.COMBAT,
            "Always attacking on the exact tick the weapon has recharged"), false);
    }

    /** Gaps between this player's recent attacks. */
    public static final class State extends CheckState {
        private Intervals intervals;
        private int lastAttack = -1;
    }

    @Override
    public State newState() {
        return new State();
    }

    @Override
    protected void configure(CheckSettings settings) {
        maxDeviation = settings.number("max-deviation");
        window = Math.max(5, (int) settings.number("window"));
    }

    @Override
    protected void inspect(TickContext context, State state) {
        int attacks = context.tick().attacks();
        if (attacks == 0 || !context.tick().exact()) {
            return;
        }
        if (state.intervals == null || state.intervals.size() != window) {
            state.intervals = new Intervals(window);
        }
        int gap = state.lastAttack < 0 ? Integer.MAX_VALUE : context.now() - state.lastAttack;
        state.lastAttack = context.now();
        boolean inScope = clicking ? gap <= LONGEST_CLICK_GAP : gap > LONGEST_CLICK_GAP && gap <= LONGEST_COOLDOWN_GAP;
        if (!inScope) {
            state.intervals.clear();
            return;
        }
        if (!state.intervals.add(gap)) {
            return;
        }
        double deviation = state.intervals.deviation();
        double mean = state.intervals.mean();
        state.intervals.clear();
        double cooldown = cooldownTicks(context);
        if (deviation > maxDeviation || !clicking && Math.abs(mean - cooldown) > 2.0) {
            return;
        }
        fail(context, state, 1.0,
            () -> clicking
                ? format("%d attacks in a row came exactly %.2f ticks apart (%.1f per second) with almost no variation.",
                    window, mean, 20.0 / mean)
                : format("%d attacks in a row landed on the tick the weapon recharged: every %.2f ticks, recharge is %.2f.",
                    window, mean, cooldown),
            () -> format("standard deviation %.3f ticks, human clicking stays above %.2f", deviation, maxDeviation));
    }

    private static double cooldownTicks(TickContext context) {
        AttributeInstance speed = context.player().getAttribute(Attribute.ATTACK_SPEED);
        return speed == null || speed.getValue() <= 0.0 ? 5.0 : 20.0 / speed.getValue();
    }
}
