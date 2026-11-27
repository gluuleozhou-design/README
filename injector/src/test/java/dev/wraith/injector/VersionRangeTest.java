package dev.wraith.injector;

import dev.wraith.injector.core.VersionRange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionRangeTest {

    @Test
    void wildcardMatchesAnything() {
        assertTrue(VersionRange.matches("*", "1.21.4"));
        assertTrue(VersionRange.matches("", "1.21.4"));
    }

    @Test
    void tildeMatchesSameMinor() {
        assertTrue(VersionRange.matches("~1.21.4", "1.21.4"));
        assertTrue(VersionRange.matches("~1.21.4", "1.21.6"));
        assertFalse(VersionRange.matches("~1.21.4", "1.21.3"));
        assertFalse(VersionRange.matches("~1.21.4", "1.22.0"));
    }

    @Test
    void comparators() {
        assertTrue(VersionRange.matches(">=1.21", "1.21.4"));
        assertTrue(VersionRange.matches(">=1.21", "1.21"));
        assertFalse(VersionRange.matches(">=1.21", "1.20.9"));
        assertTrue(VersionRange.matches("<1.22", "1.21.4"));
        assertFalse(VersionRange.matches("<1.21", "1.21.0"));
    }

    @Test
    void exactAndPrefix() {
        assertTrue(VersionRange.matches("1.21.4", "1.21.4"));
        assertTrue(VersionRange.matches("1.21", "1.21.4"));
        assertFalse(VersionRange.matches("1.20", "1.21.4"));
    }

    @Test
    void handlesPreReleaseSuffixes() {
        assertTrue(VersionRange.matches("~1.21.4", "1.21.4-rc1"));
    }
}
