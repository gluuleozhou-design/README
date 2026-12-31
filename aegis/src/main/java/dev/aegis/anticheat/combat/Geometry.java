package dev.aegis.anticheat.combat;

/** Ray and box maths, on plain numbers so hot paths allocate nothing. */
public final class Geometry {

    private Geometry() {
    }

    /** View direction for a yaw and pitch, as {x, y, z}. */
    public static double[] direction(float yaw, float pitch) {
        double pitchRadians = Math.toRadians(pitch);
        double yawRadians = Math.toRadians(yaw);
        double horizontal = Math.cos(pitchRadians);
        return new double[] {-Math.sin(yawRadians) * horizontal, -Math.sin(pitchRadians), Math.cos(yawRadians) * horizontal};
    }

    /** Distance from a point to the closest point of a box; 0 inside it. */
    public static double distanceToBox(double px, double py, double pz, double minX, double minY, double minZ,
                                       double maxX, double maxY, double maxZ) {
        double dx = Math.max(Math.max(minX - px, 0.0), px - maxX);
        double dy = Math.max(Math.max(minY - py, 0.0), py - maxY);
        double dz = Math.max(Math.max(minZ - pz, 0.0), pz - maxZ);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Distance along a ray to a box; 0 when it starts inside, positive infinity when it misses. */
    public static double rayToBox(double px, double py, double pz, double[] direction, double minX, double minY,
                                  double minZ, double maxX, double maxY, double maxZ) {
        double near = 0.0;
        double far = Double.POSITIVE_INFINITY;
        for (int axis = 0; axis < 3; axis++) {
            double origin = axis == 0 ? px : axis == 1 ? py : pz;
            double min = axis == 0 ? minX : axis == 1 ? minY : minZ;
            double max = axis == 0 ? maxX : axis == 1 ? maxY : maxZ;
            double step = direction[axis];
            if (Math.abs(step) < 1.0E-9) {
                if (origin < min || origin > max) {
                    return Double.POSITIVE_INFINITY;
                }
                continue;
            }
            double a = (min - origin) / step;
            double b = (max - origin) / step;
            near = Math.max(near, Math.min(a, b));
            far = Math.min(far, Math.max(a, b));
            if (near > far) {
                return Double.POSITIVE_INFINITY;
            }
        }
        return near;
    }

    /** How far a point lies from a ray, or its distance to the origin when it lies behind. */
    public static double distanceToRay(double ox, double oy, double oz, double[] direction, double px, double py, double pz) {
        double dx = px - ox;
        double dy = py - oy;
        double dz = pz - oz;
        double along = Math.max(0.0, dx * direction[0] + dy * direction[1] + dz * direction[2]);
        dx -= direction[0] * along;
        dy -= direction[1] * along;
        dz -= direction[2] * along;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Smallest angle between two headings, in degrees. */
    public static double angleBetween(double from, double to) {
        double difference = Math.abs(to - from) % 360.0;
        return difference > 180.0 ? 360.0 - difference : difference;
    }
}
