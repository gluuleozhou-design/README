package dev.aegis.anticheat.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PhysicsTest {

    @Test
    void jumpReachesTheKnownVanillaHeight() {
        double velocity = 0.42F;
        double height = 0.0;
        while (velocity > 0.0) {
            height += velocity;
            velocity = Physics.fall(velocity, 0.08);
        }
        assertEquals(1.2522, height, 0.001);
    }

    @Test
    void fallSpeedApproachesTerminalVelocity() {
        double velocity = 0.0;
        for (int i = 0; i < 2000; i++) {
            velocity = Physics.fall(velocity, 0.08);
        }
        assertEquals(-3.92, velocity, 0.001);
    }

    @Test
    void sprintingOnStoneSettlesAtTheKnownSpeed() {
        double speed = 0.0;
        for (int i = 0; i < 200; i++) {
            speed = speed * Physics.retention(true, 0.6F) + Physics.groundAcceleration(0.1 * Physics.SPRINT_MULTIPLIER, 0.6F);
        }
        // 5.612 blocks per second for straight input, which is 0.98 of the most any input can give.
        assertEquals(5.612 / 20.0, speed * 0.98, 0.001);
    }

    @Test
    void bounceNeverExceedsTheLandingSpeed() {
        assertTrue(Physics.bounce(-1.0, 0.08) < 1.0);
        assertEquals(Physics.fall(0.0, 0.08), Physics.bounce(0.0, 0.08));
    }
}
