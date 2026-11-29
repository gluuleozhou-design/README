package dev.wraith.render;

import dev.wraith.render.vector.Clip;
import dev.wraith.render.vector.Palette;
import dev.wraith.render.vector.ShapeBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * Wraith's mark: a lotus, for life, death, rebirth and beauty. Ten pointed petals fan out of one
 * base point (a pair behind, a pair far out, a big side pair, a wide low pair, the tall centre
 * petal and the drop below), drawn flat in one colour. Each petal is cut by the petals in front
 * of it plus a hairline gap, so the seams between them are real, see-through lines.
 * <p>
 * Pure geometry, so the same code draws the menu's opening, the HUD mark, the icon and the
 * offline previews. Flower units: about 2 wide, petals meet at (0, 0), the centre petal reaches
 * 0.92 up and the drop 0.5 down; draw with a centre point and a scale.
 */
public final class Lotus {
    private Lotus() {}

    public static final int BEHIND = 0, FAR = 1, SIDE = 2, LOW = 3, CENTER = 4, DROP = 5, LAYERS = 6;

    //                                      angle, length, width, bend (left petal of a pair)
    private static final float[][] OPEN = {
            {-30f, 0.90f, 0.36f, 0.04f},
            {-68f, 0.95f, 0.36f, 0.07f},
            {-52f, 1.00f, 0.45f, 0.06f},
            {-85f, 0.98f, 0.30f, 0.13f},
            {0f, 0.93f, 0.64f, 0f},
            {180f, 0.52f, 0.34f, 0f},
    };
    /** The closed pod: petals folded up round the centre one, two little sepals under it. */
    private static final float[][] BUD = {
            {-8f, 0.60f, 0.32f, -0.02f},
            {-22f, 0.40f, 0.22f, 0f},
            {-15f, 0.62f, 0.42f, -0.07f},
            {-48f, 0.34f, 0.24f, 0.08f},
            {0f, 0.68f, 0.50f, 0f},
            {180f, 0.20f, 0.20f, 0f},
    };

    /**
     * A lotus's petal set, back to front. Per layer: open and bud pose {angle, length, width, bend},
     * whether it's a mirrored pair, the taper at the base and the tip (higher = sharper), when it
     * starts opening in the bloom, how jagged its edges are, and how hard its tip hooks (curl: the
     * midline bends with the cube of the way along, so a petal can sweep out and hook back in like a
     * horn). Each model has its own.
     */
    public static final class Form {
        public final String name;
        final float[][] open, bud;
        final boolean[] pair;
        final float[] baseTaper, tipTaper, start, serr, curl;

        Form(String name, float[][] open, float[][] bud, boolean[] pair, float[] baseTaper, float[] tipTaper, float[] start, float[] serr) {
            this(name, open, bud, pair, baseTaper, tipTaper, start, serr, new float[open.length]);
        }

        Form(String name, float[][] open, float[][] bud, boolean[] pair, float[] baseTaper, float[] tipTaper, float[] start, float[] serr, float[] curl) {
            this.name = name; this.open = open; this.bud = bud; this.pair = pair;
            this.baseTaper = baseTaper; this.tipTaper = tipTaper; this.start = start; this.serr = serr; this.curl = curl;
        }

        public int layers() { return open.length; }
    }

    /** Nexus: the original mark. Ten petals, one flat colour. */
    public static final Form NEXUS = new Form("Nexus", OPEN, BUD,
            new boolean[]{true, true, true, true, false, false},
            new float[]{0.62f, 0.62f, 0.60f, 0.52f, 1.0f, 0.72f},
            new float[]{1.0f, 1.0f, 1.0f, 1.05f, 0.95f, 1.15f},
            new float[]{0.12f, 0.05f, 0.08f, 0f, 0.14f, 0.18f},
            new float[6]);

    /** Sentinel: broad, rounded petals that overlap like a shield, with an extra inner pair. */
    public static final Form SENTINEL = new Form("Sentinel",
            new float[][]{{-27f, 0.86f, 0.52f, 0.02f}, {-62f, 0.90f, 0.54f, 0.04f}, {-45f, 0.95f, 0.64f, 0.03f}, {-82f, 0.90f, 0.46f, 0.07f},
                    {-17f, 0.86f, 0.54f, 0.0f}, {0f, 0.92f, 0.80f, 0f}, {180f, 0.46f, 0.46f, 0f}},
            new float[][]{{-8f, 0.58f, 0.40f, -0.02f}, {-20f, 0.40f, 0.30f, 0f}, {-14f, 0.60f, 0.50f, -0.06f}, {-44f, 0.34f, 0.32f, 0.06f},
                    {-6f, 0.58f, 0.44f, 0f}, {0f, 0.66f, 0.60f, 0f}, {180f, 0.20f, 0.24f, 0f}},
            new boolean[]{true, true, true, true, true, false, false},
            new float[]{0.80f, 0.80f, 0.78f, 0.70f, 0.85f, 1.15f, 0.85f},
            new float[]{0.72f, 0.72f, 0.70f, 0.78f, 0.70f, 0.66f, 0.85f},
            new float[]{0.12f, 0.05f, 0.08f, 0f, 0.11f, 0.14f, 0.18f},
            new float[7]);

    /** Revenant: long, narrow petals that come to needle points and curl outwards, thin blades between them. */
    public static final Form REVENANT = new Form("Revenant",
            new float[][]{{-31f, 0.98f, 0.30f, 0.10f}, {-71f, 1.02f, 0.28f, 0.16f}, {-41f, 1.14f, 0.13f, 0.06f}, {-53f, 1.08f, 0.36f, 0.12f},
                    {-91f, 1.00f, 0.24f, 0.22f}, {0f, 1.06f, 0.48f, 0f}, {180f, 0.62f, 0.24f, 0f}},
            new float[][]{{-8f, 0.62f, 0.26f, -0.02f}, {-22f, 0.42f, 0.20f, 0f}, {-10f, 0.50f, 0.10f, 0f}, {-15f, 0.64f, 0.32f, -0.06f},
                    {-48f, 0.36f, 0.20f, 0.08f}, {0f, 0.70f, 0.40f, 0f}, {180f, 0.22f, 0.16f, 0f}},
            new boolean[]{true, true, true, true, true, false, false},
            new float[]{0.55f, 0.55f, 0.50f, 0.55f, 0.48f, 0.85f, 0.65f},
            new float[]{1.70f, 1.70f, 2.00f, 1.65f, 1.80f, 1.55f, 1.90f},
            new float[]{0.12f, 0.05f, 0.03f, 0.08f, 0f, 0.14f, 0.18f},
            new float[7]);

    /**
     * Oblivion: a crown of thorns. Wide outer blades sweep out low and flick up to needle tips,
     * thorns rise between them, two inner arches cradle a tall spike. Every petal is concave-edged
     * and sharp, no drop below: the flower ends in a point where the petals meet.
     */
    public static final Form OBLIVION = new Form("Oblivion",
            //            outer sweep                    thorns                         arches                       spike
            new float[][]{{-82f, 1.28f, 0.34f, 0.26f}, {-50f, 1.08f, 0.30f, 0.10f}, {-20f, 0.75f, 0.32f, 0.02f}, {0f, 1.36f, 0.30f, 0f}},
            new float[][]{{-22f, 0.40f, 0.18f, 0f}, {-12f, 0.46f, 0.20f, 0f}, {-6f, 0.44f, 0.24f, 0f}, {0f, 0.62f, 0.28f, 0f}},
            new boolean[]{true, true, true, false},
            new float[]{0.38f, 0.40f, 0.55f, 0.85f},
            new float[]{2.30f, 2.20f, 1.60f, 2.20f},
            new float[]{0.00f, 0.05f, 0.10f, 0.14f},
            new float[4],
            new float[]{0.26f, 0.08f, 0f, 0f});

    /** The form the active model gives the mark (set by the model system; Nexus by default). */
    private static Form form = NEXUS;

    public static Form form() { return form; }

    public static void use(Form f) { if (f != null) form = f; }

    public static Form forModel(dev.wraith.model.Model m) {
        return switch (m) {
            case SENTINEL -> SENTINEL;
            case REVENANT -> REVENANT;
            case OBLIVION -> OBLIVION;
            default -> NEXUS;
        };
    }

    private static float[] ones(int n) { float[] a = new float[n]; java.util.Arrays.fill(a, 1f); return a; }

    /** Half-width along a petal (0 at the base and tip, 1 at its widest). */
    private static float profile(float s, float a, float c) {
        if (s <= 0f || s >= 1f) return 0f;
        float m = a / (a + c);
        double peak = Math.pow(m, a) * Math.pow(1.0 - m, c);
        return (float) (Math.pow(s, a) * Math.pow(1.0 - s, c) / peak);
    }

    /** One petal's outline (world coordinates): base at (bx, by), pointing at {@code angDeg} (0 = up, clockwise). */
    public static float[] petal(float bx, float by, float k, float angDeg, float len, float wid, float bend) {
        return petal(bx, by, k, angDeg, len, wid, bend, 0.62f, 1.0f);
    }

    public static float[] petal(float bx, float by, float k, float angDeg, float len, float wid, float bend, float taperA, float taperC) {
        return petal(bx, by, k, angDeg, len, wid, bend, taperA, taperC, 0f);
    }

    public static float[] petal(float bx, float by, float k, float angDeg, float len, float wid, float bend, float taperA, float taperC, float serr) {
        return petal(bx, by, k, angDeg, len, wid, bend, taperA, taperC, serr, 0f);
    }

    /**
     * @param serr how jagged the edges are (0 smooth): teeth along the middle of the petal.
     * @param curl how hard the tip hooks: the midline bends with t^3 on top of {@code bend}'s t^2.
     */
    public static float[] petal(float bx, float by, float k, float angDeg, float len, float wid, float bend, float taperA, float taperC, float serr, float curl) {
        int n = serr > 0f ? 40 : curl != 0f ? 26 : 18;
        double a = Math.toRadians(angDeg);
        float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
        float[] out = new float[n * 4];
        int o = 0;
        for (int side = -1; side <= 1; side += 2) {
            for (int j = 0; j <= n; j++) {
                int i = side < 0 ? j : n - j;
                if (side > 0 && (j == 0 || j == n)) continue; // tip and base are shared
                float t = i / (float) n;
                float px = len * (bend * t * t + curl * t * t * t), py = -len * t;
                float tx = len * (2f * bend * t + 3f * curl * t * t), ty = -len;
                float tl = (float) Math.sqrt(tx * tx + ty * ty);
                float nx = -ty / tl, ny = tx / tl;
                float hw = wid * 0.5f * profile(t, taperA, taperC);
                if (serr > 0f && t > 0.42f && t < 0.9f) { // a few hooked teeth towards the tip
                    float saw = ((t - 0.42f) * 6.25f) % 1f;
                    hw *= 1f + serr * (saw * saw - 0.35f) * 2.2f * (float) Math.sin(Math.PI * (t - 0.42f) / 0.48f);
                }
                float x0 = px + side * nx * hw, y0 = py + side * ny * hw;
                out[o++] = bx + k * (x0 * ca - y0 * sa);
                out[o++] = by + k * (x0 * sa + y0 * ca);
            }
        }
        return java.util.Arrays.copyOf(out, o);
    }

    /**
     * The visible petal pieces, back to front.
     *
     * @param open  per layer: how far each petal has swung open (0 pod .. 1 open, may overshoot)
     * @param grow  per layer: how far each petal has grown to full size (0 .. 1)
     * @param sway  per layer extra opening in degrees, or null
     * @param rot   the whole flower's tilt in degrees
     * @param gap   width of the seams between petals (output units); 0 = no cuts
     */
    public static List<float[]> pieces(float cx, float cy, float k, float[] open, float[] grow, float[] sway, float rot, float gap) {
        Form f = form;
        List<float[]> raw = new ArrayList<>(f.layers() * 2);
        for (int layer = 0; layer < f.layers(); layer++) {
            float[] a = f.bud[layer], b = f.open[layer];
            float p = layer < open.length ? open[layer] : 1f, g = layer < grow.length ? grow[layer] : 1f;
            float ang = a[0] + (b[0] - a[0]) * p + (sway == null || layer >= sway.length ? 0f : sway[layer]);
            float len = Math.max(0.02f, a[1] + (b[1] - a[1]) * g);
            float wid = Math.max(0.02f, a[2] + (b[2] - a[2]) * g);
            float bend = a[3] + (b[3] - a[3]) * g;
            float ta = f.baseTaper[layer], tc = f.tipTaper[layer], sr = f.serr[layer] * g, cu = f.curl[layer] * g;
            if (f.pair[layer]) {
                raw.add(petal(cx, cy, k, ang + rot, len, wid, bend, ta, tc, sr, cu));
                raw.add(petal(cx, cy, k, -ang + rot, len, wid, -bend, ta, tc, sr, -cu));
            } else {
                raw.add(petal(cx, cy, k, ang + rot, len, wid, bend, ta, tc, sr, cu));
            }
        }
        if (gap <= 0f) return raw;
        int n = raw.size();
        float[][] cut = new float[n][], cutBox = new float[n][], box = new float[n][];
        for (int i = 0; i < n; i++) {
            cut[i] = Clip.offset(raw.get(i), gap);
            cutBox[i] = Clip.bounds(cut[i]);
            box[i] = Clip.bounds(raw.get(i));
        }
        List<float[]> out = new ArrayList<>(n + 4);
        for (int i = 0; i < n; i++) {
            List<float[]> vis = new ArrayList<>();
            vis.add(raw.get(i));
            for (int j = i + 1; j < n && !vis.isEmpty(); j++) {
                if (!Clip.overlaps(box[i], cutBox[j])) continue;
                List<float[]> next = new ArrayList<>();
                for (float[] piece : vis) next.addAll(Clip.difference(piece, cut[j]));
                vis = next;
            }
            out.addAll(vis);
        }
        return out;
    }

    /** Fills the pieces in one flat colour (or palette tone when {@code tone} >= 0). */
    public static void fill(ShapeBuilder b, List<float[]> pieces, int tone, int color) {
        for (float[] p : pieces) {
            if (p.length < 6) continue;
            if (tone < 0) b.gradient(color, color, 0f, 0f, 1f, 0f);
            b.move(p[0], p[1]);
            for (int i = 2; i + 1 < p.length; i += 2) b.line(p[i], p[i + 1]);
            b.fill(Math.max(tone, 0));
        }
    }

    /** The open flower as one flat palette tone with hairline seams: the icon. */
    public static void icon(ShapeBuilder b, float cx, float cy, float scale, float gap) {
        fill(b, pieces(cx, cy, scale, ones(form.layers()), ones(form.layers()), null, 0f, gap), Palette.BASE, 0);
    }

    /** The open flower, still, in one colour (gently swaying when {@code time} > 0). */
    public static void still(ShapeBuilder b, float cx, float cy, float scale, int color, float gap, float time) {
        int n = form.layers();
        float[] sway = time > 0f ? new float[n] : null;
        if (sway != null) idle(time, 1f, sway);
        fill(b, pieces(cx, cy, scale, ones(n), ones(n), sway, 0f, gap), -1, color);
    }

    /** A closed pod, breathing (empty pages: something still to come). */
    public static void pod(ShapeBuilder b, float cx, float cy, float scale, int color, float gap, float time) {
        float[] p = new float[form.layers()];
        for (int i = 0; i < p.length; i++) p[i] = 0.05f + 0.05f * (float) Math.sin(time * 1.3f + i * 0.5f);
        fill(b, pieces(cx, cy, scale, p, p, null, 0f, gap), -1, color);
    }

    // ------------------------------------------------------------------ the opening

    /** When each stage happens, in seconds after the menu opens (at animation speed 1). */
    public static final float POP = 0.26f, TREMBLE = 0.52f, BLOOM = 0.78f, FLASH = 1.28f, DURATION = 2.6f;

    /** A spring released at x = 0 (seconds): overshoots about a quarter, settles in ~0.7 s. */
    static float spring(float x, float zeta, float omega) {
        if (x <= 0f) return 0f;
        float wd = omega * (float) Math.sqrt(1f - zeta * zeta);
        float e = (float) Math.exp(-zeta * omega * x);
        return 1f - e * ((float) Math.cos(wd * x) + zeta * omega / wd * (float) Math.sin(wd * x));
    }

    /** A critically damped approach (no overshoot). */
    static float settle(float x, float omega) {
        if (x <= 0f) return 0f;
        float e = (float) Math.exp(-omega * x);
        return 1f - e * (1f + omega * x);
    }

    public static float clamp01(float v) { return v < 0f ? 0f : v > 1f ? 1f : v; }

    static float smooth(float v) {
        v = clamp01(v);
        return v * v * (3f - 2f * v);
    }

    /** Idle movement once open: each layer breathes a little, out of step. */
    static void idle(float t, float amount, float[] out) {
        for (int i = 0; i < out.length; i++) out[i] = (float) Math.sin(t * 1.15f + i * 0.9f) * 1.3f * amount;
    }

    /** Petal poses at time t: open (spring) and grow (smooth) per layer. */
    static void pose(float t, float[] open, float[] grow) {
        for (int i = 0; i < open.length; i++) {
            float x = t - BLOOM - form.start[i];
            open[i] = spring(x, 0.42f, 13f);
            grow[i] = settle(x, 9f);
        }
    }

    /** The slow breath once it's open (a scale factor around 1). */
    public static float breathe(float t) {
        return 1f + 0.014f * (float) Math.sin(t * 1.7f) * smooth((t - FLASH - 0.4f) / 0.8f);
    }

    /** After this the opening is over and the flower is simply open (and breathing). */
    public static final float END = 2.9f;

    /** How big the whole flower is at time t (0 before the pod pops). */
    public static float size(float t) {
        float pop = spring(t - POP, 0.38f, 17f);
        return pop * (0.90f + 0.10f * settle(t - BLOOM, 7f));
    }

    /**
     * The whole opening at time {@code t} (seconds since the menu opened, at animation speed 1):
     * light gathers into a seed, a pod pops out with a shockwave, trembles, then the petals burst
     * open outer-first on springs, trailing echoes, with light rays fanning out behind; at full
     * bloom a white flash, two shockwaves, a burst of loose petals and sparkles; then it settles
     * and breathes. {@code baseY} is where the petals meet; {@code gap} is the seam width.
     */
    public static void scene(ShapeBuilder b, float cx, float baseY, float k, float t, int petal, int glow, float gap) {
        scene(b, cx, baseY, k, t, petal, glow, gap, true);
    }

    /** As above; {@code flower} false leaves the flower itself (and its flashes) to the caller (the edge-lit one). */
    public static void scene(ShapeBuilder b, float cx, float baseY, float k, float t, int petal, int glow, float gap, boolean flower) {
        int white = 0xFFFFFFFF;
        float seedY = baseY - k * 0.30f;

        // light rays behind, from the start of the bloom until a while after the flash
        float rays = smooth((t - BLOOM) / (FLASH - BLOOM)) * (1f - smooth((t - FLASH - 0.15f) / 1.1f));
        if (rays > 0.01f) {
            for (int i = 0; i < 16; i++) {
                double a = Math.toRadians(-90 + i * 22.5 + t * 14f + (i % 2) * 6);
                float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                float r0 = k * 0.12f, r1 = k * (i % 2 == 0 ? 1.75f : 1.25f);
                float w0 = k * 0.015f, w1 = k * (i % 2 == 0 ? 0.15f : 0.10f);
                int c0 = withAlpha(glow, 0.22f * rays), c1 = withAlpha(glow, 0f);
                b.gradient(c0, c1, cx + cs * r0, seedY + sn * r0, cx + cs * r1, seedY + sn * r1);
                b.poly(0, cx + cs * r0 - sn * w0, seedY + sn * r0 + cs * w0, cx + cs * r1 - sn * w1, seedY + sn * r1 + cs * w1,
                        cx + cs * r1 + sn * w1, seedY + sn * r1 - cs * w1, cx + cs * r0 + sn * w0, seedY + sn * r0 - cs * w0);
            }
        }

        // light gathering into a seed before the pod
        if (t < POP + 0.12f) {
            for (int i = 0; i < 9; i++) {
                float x = clamp01((t - i * 0.018f) / 0.30f);
                if (x <= 0f || x >= 1f) continue;
                double a = Math.toRadians(i * 40 + x * 220);
                float r = k * 1.5f * (float) Math.pow(1f - x, 1.4);
                float al = (float) Math.sin(Math.PI * x) * 0.9f;
                b.gradient(withAlpha(glow, al), withAlpha(glow, al), 0, 0, 1, 0).circle(0, cx + (float) Math.cos(a) * r, seedY + (float) Math.sin(a) * r * 0.85f, k * 0.035f);
            }
            float seed = smooth(t / 0.22f) * (1f - smooth((t - POP) / 0.12f));
            if (seed > 0.01f) {
                b.gradient(withAlpha(white, 0.9f * seed), withAlpha(white, 0.9f * seed), 0, 0, 1, 0).circle(0, cx, seedY, k * 0.06f * seed);
                b.gradient(withAlpha(glow, 0.35f * seed), withAlpha(glow, 0.35f * seed), 0, 0, 1, 0).circle(0, cx, seedY, k * 0.13f * seed);
            }
        }

        float size = size(t);
        if (size <= 0.002f) return;
        float kk = k * size * breathe(t);
        float[] open = new float[form.layers()], grow = new float[form.layers()];
        pose(t, open, grow);
        float tremble = t > TREMBLE && t < BLOOM + 0.05f
                ? (float) Math.sin((t - TREMBLE) * 64f) * 2.4f * (float) Math.sin(Math.PI * clamp01((t - TREMBLE) / (BLOOM + 0.05f - TREMBLE))) : 0f;

        // echoes trailing the petals as they burst open
        if (t > BLOOM && t < BLOOM + 0.75f) {
            float fade = 1f - smooth((t - BLOOM - 0.35f) / 0.4f);
            float[] eo = new float[form.layers()], eg = new float[form.layers()];
            for (int e = 3; e >= 1; e--) {
                float te = t - e * 0.045f;
                pose(te, eo, eg);
                float ek = k * size(te);
                fill(b, pieces(cx, baseY, ek, eo, eg, null, 0f, gap), -1, withAlpha(glow, (0.30f - e * 0.075f) * fade));
            }
        }

        // loose petals flung out at full bloom
        float x = t - FLASH;
        if (x > 0f && x < 1.1f) {
            for (int i = 0; i < 11; i++) {
                double a = Math.toRadians(-172 + i * 16.4 + (i % 3) * 5);
                float speed = k * (1.15f + 0.45f * ((i * 7) % 5) / 4f);
                float d = k * 0.3f + speed * x * (1f - 0.42f * x);
                float px = cx + (float) Math.cos(a) * d, py = seedY + (float) Math.sin(a) * d + k * 0.55f * x * x;
                float al = (float) Math.pow(clamp01(1f - x / 1.1f), 1.5);
                float spin = (i % 2 == 0 ? 1 : -1) * x * 300f + i * 37f;
                float[] pp = petal(px, py, k, spin, 0.17f, 0.10f, 0f);
                List<float[]> one = new ArrayList<>(1);
                one.add(pp);
                fill(b, one, -1, withAlpha(i % 3 == 0 ? white : petal, al));
            }
        }

        // the flower (unless the caller draws its own)
        if (flower) {
            List<float[]> flowerParts = pieces(cx, baseY, kk, open, grow, null, tremble, gap);
            fill(b, flowerParts, -1, petal);

            // the flash: the flower burns white and fades back
            float flash = t < FLASH ? smooth((t - FLASH + 0.10f) / 0.10f) * 0.55f : 0.92f * (float) Math.exp(-(t - FLASH) * 5.5f);
            if (flash > 0.01f) fill(b, flowerParts, -1, withAlpha(white, flash));
            // and the pod's own little flash when it pops
            float podFlash = t > POP ? 0.7f * (float) Math.exp(-(t - POP) * 9f) : 0f;
            if (podFlash > 0.01f && t < BLOOM) fill(b, flowerParts, -1, withAlpha(white, podFlash));
        }

        // shockwaves: one when the pod pops, two at full bloom
        shock(b, cx, seedY, k, t - POP, 0.9f, 0.45f, glow);
        shock(b, cx, seedY, k, t - FLASH, 1.9f, 0.7f, white);
        shock(b, cx, seedY, k, t - FLASH - 0.13f, 1.5f, 0.45f, glow);

        // sparkles around it as it opens
        if (x > -0.05f && x < 1.3f) {
            for (int i = 0; i < 8; i++) {
                float p = clamp01((x - (i % 4) * 0.07f) / 0.9f);
                if (p <= 0f || p >= 1f) continue;
                double a = Math.toRadians(-160 + i * 20.5 + (i % 2) * 11);
                float d = k * (0.55f + 0.7f * (1f - (1f - p) * (1f - p)));
                float px = cx + (float) Math.cos(a) * d, py = seedY + (float) Math.sin(a) * d * 0.85f;
                float s = k * (0.06f + 0.035f * (i % 3)) * (float) Math.sin(Math.PI * p);
                sparkle(b, px, py, s, p * 120f, withAlpha(i % 2 == 0 ? white : glow, 0.95f * (float) Math.sin(Math.PI * p)));
            }
        }
    }

    private static void shock(ShapeBuilder b, float cx, float cy, float k, float x, float reach, float alpha, int color) {
        float d = 0.75f;
        if (x <= 0f || x >= d) return;
        float p = x / d;
        float e = 1f - (1f - p) * (1f - p) * (1f - p);
        float r = k * (0.2f + reach * e);
        float w = Math.max(k * 0.012f, k * 0.05f * (1f - p));
        int c = withAlpha(color, alpha * (1f - p) * (1f - p));
        b.gradient(c, c, 0, 0, 1, 0).ring(0, cx, cy, r + w / 2f, Math.max(0f, r - w / 2f));
    }

    private static void sparkle(ShapeBuilder b, float cx, float cy, float s, float rot, int color) {
        if (s <= 0.01f) return;
        float[] p = new float[16];
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(rot - 90 + 45 * i);
            float r = i % 2 == 0 ? s : s * 0.26f;
            p[i * 2] = cx + (float) Math.cos(a) * r;
            p[i * 2 + 1] = cy + (float) Math.sin(a) * r;
        }
        b.gradient(color, color, 0, 0, 1, 0).poly(0, p);
    }

    static int withAlpha(int c, float a) {
        return (c & 0x00FFFFFF) | (Math.round(clamp01(a) * ((c >>> 24) & 0xFF)) << 24);
    }
}
