package dev.wraith.render.vector;

/**
 * One filled piece of a {@link Shape}: triangles to fill, and the outline loops that get a
 * one-pixel feather (the anti-aliasing) when drawn. Coordinates are in the shape's own units;
 * the renderer scales them. Colour comes from a palette tone, or from an explicit two-stop
 * gradient along an axis.
 */
public final class Part {
    /** Palette tone, or -1 when {@link #c0}/{@link #c1} are used. */
    public final int tone;
    /** x, y per vertex; three vertices per triangle. */
    public final float[] tris;
    /** Each loop: x, y, nx, ny per vertex (n is the outward miter direction, unit-free). */
    public final float[][] loops;

    // explicit gradient: colour = lerp(c0, c1, clamp01((x - gx) * gdx + (y - gy) * gdy))
    public int c0, c1;
    public float gx, gy, gdx, gdy;

    Part(int tone, float[] tris, float[][] loops) {
        this.tone = tone;
        this.tris = tris;
        this.loops = loops;
    }

    /** Colour of this part at (x, y) when it uses an explicit gradient. */
    public int colorAt(float x, float y) {
        if (c0 == c1) return c0;
        float t = (x - gx) * gdx + (y - gy) * gdy;
        return lerp(c0, c1, t < 0f ? 0f : t > 1f ? 1f : t);
    }

    static int lerp(int a, int b, float t) {
        int aa = a >>> 24, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = b >>> 24, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }
}
