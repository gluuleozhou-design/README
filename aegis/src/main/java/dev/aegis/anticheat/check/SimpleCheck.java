package dev.aegis.anticheat.check;

/** A check that remembers nothing beyond its evidence. */
public abstract class SimpleCheck extends Check<CheckState> {

    protected SimpleCheck(CheckInfo info) {
        super(info);
    }

    @Override
    public final CheckState newState() {
        return new CheckState();
    }
}
