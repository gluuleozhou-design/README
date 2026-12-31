package dev.aegis.anticheat.combat;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GeometryTest {

    @Test
    void directionsFollowMinecraftsConvention() {
        assertArrayEquals(new double[] {0, 0, 1}, Geometry.direction(0, 0), 1.0E-9);
        assertArrayEquals(new double[] {-1, 0, 0}, Geometry.direction(90, 0), 1.0E-9);
        assertArrayEquals(new double[] {0, -1, 0}, Geometry.direction(0, 90), 1.0E-9);
    }

    @Test
    void boxDistanceIsZeroInsideAndExactOutside() {
        assertEquals(0.0, Geometry.distanceToBox(0.5, 0.5, 0.5, 0, 0, 0, 1, 1, 1));
        assertEquals(2.0, Geometry.distanceToBox(3.0, 0.5, 0.5, 0, 0, 0, 1, 1, 1));
        assertEquals(Math.sqrt(3), Geometry.distanceToBox(2, 2, 2, 0, 0, 0, 1, 1, 1), 1.0E-9);
    }

    @Test
    void raysHitMissAndStartInside() {
        double[] forward = {0, 0, 1};
        assertEquals(3.0, Geometry.rayToBox(0, 0, 0, forward, -1, -1, 3, 1, 1, 4));
        assertEquals(Double.POSITIVE_INFINITY, Geometry.rayToBox(2, 0, 0, forward, -1, -1, 3, 1, 1, 4));
        assertEquals(Double.POSITIVE_INFINITY, Geometry.rayToBox(0, 0, 5, forward, -1, -1, 3, 1, 1, 4));
        assertEquals(0.0, Geometry.rayToBox(0, 0, 3.5, forward, -1, -1, 3, 1, 1, 4));
    }

    @Test
    void anglesWrapAround() {
        assertEquals(2.0, Geometry.angleBetween(179, -179), 1.0E-9);
        assertEquals(10.0, Geometry.angleBetween(725, 15), 1.0E-9);
        assertEquals(180.0, Geometry.angleBetween(0, 180), 1.0E-9);
    }

    @Test
    void pointsBehindTheRayAreMeasuredFromItsStart() {
        double[] forward = {0, 0, 1};
        assertEquals(1.0, Geometry.distanceToRay(0, 0, 0, forward, 1, 0, 5), 1.0E-9);
        assertEquals(5.0, Geometry.distanceToRay(0, 0, 0, forward, 0, 0, -5), 1.0E-9);
    }
}
