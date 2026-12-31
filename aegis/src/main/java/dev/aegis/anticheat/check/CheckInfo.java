package dev.aegis.anticheat.check;

/**
 * What a check is called and what it looks for.
 *
 * @param id       key of its section in checks.yml
 * @param name     name shown in alerts
 * @param variant  which detection of that name this is, or null when there is only one
 * @param category group it is listed under
 * @param summary  one line for /aegis checks
 */
public record CheckInfo(String id, String name, String variant, CheckCategory category, String summary) {

    public String displayName() {
        return variant == null ? name : name + " " + variant;
    }
}
