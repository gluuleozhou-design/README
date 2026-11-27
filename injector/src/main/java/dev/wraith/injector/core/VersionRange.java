package dev.wraith.injector.core;

/**
 * A small matcher for the Fabric-style Minecraft version ranges that appear in {@code
 * fabric.mod.json} ({@code depends.minecraft}).
 *
 * <p>Supports the forms Wraith-class mods actually use: {@code *} (any), an exact version, a
 * tilde range {@code ~1.21.4} (same major.minor, patch &ge; given), and simple comparator ranges
 * {@code >=1.21}, {@code >1.20}, {@code <=1.21.4}, {@code <1.22}. Unknown syntaxes fall back to a
 * prefix match so the check stays useful rather than throwing.</p>
 */
public final class VersionRange {

    private VersionRange() {
    }

    public static boolean matches(String range, String version) {
        if (range == null || version == null) {
            return false;
        }
        range = range.trim();
        version = cleanVersion(version);
        if (range.equals("*") || range.isEmpty()) {
            return true;
        }
        // A space/"||"-separated set: any match wins.
        for (String part : range.split("\\|\\|")) {
            if (matchSingle(part.trim(), version)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchSingle(String range, String version) {
        if (range.isEmpty() || range.equals("*")) {
            return true;
        }
        if (range.startsWith("~")) {
            int[] base = parse(range.substring(1));
            int[] v = parse(version);
            return v[0] == base[0] && v[1] == base[1] && cmp(v, base) >= 0;
        }
        if (range.startsWith(">=")) {
            return cmp(parse(version), parse(range.substring(2))) >= 0;
        }
        if (range.startsWith("<=")) {
            return cmp(parse(version), parse(range.substring(2))) <= 0;
        }
        if (range.startsWith(">")) {
            return cmp(parse(version), parse(range.substring(1))) > 0;
        }
        if (range.startsWith("<")) {
            return cmp(parse(version), parse(range.substring(1))) < 0;
        }
        if (range.startsWith("=")) {
            return cmp(parse(version), parse(range.substring(1))) == 0;
        }
        // Exact or prefix.
        if (range.equals(version)) {
            return true;
        }
        return version.startsWith(range + ".") || version.startsWith(range);
    }

    private static String cleanVersion(String v) {
        // strip a leading 'v' and any pre-release/build suffix after a '-' or '+'
        v = v.trim();
        if (v.startsWith("v")) {
            v = v.substring(1);
        }
        int cut = v.indexOf('-');
        if (cut < 0) {
            cut = v.indexOf('+');
        }
        return cut > 0 ? v.substring(0, cut) : v;
    }

    private static int[] parse(String v) {
        v = cleanVersion(v);
        String[] parts = v.split("\\.");
        int[] out = new int[]{0, 0, 0};
        for (int i = 0; i < 3 && i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9].*$", ""));
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static int cmp(int[] a, int[] b) {
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) {
                return Integer.compare(a[i], b[i]);
            }
        }
        return 0;
    }
}
