package dev.wraith.render;

import dev.wraith.WraithClient;
import dev.wraith.config.ClientSettings;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Pooled 2D particles: faint drifting ice motes and short spark bursts. Storage is a fixed set
 * of arrays, nothing is allocated while running, and the whole system draws in one batch.
 */
public final class ParticleSystem {
    public static final int HARD_CAP = 256;

    private final float[] x = new float[HARD_CAP], y = new float[HARD_CAP];
    private final float[] vx = new float[HARD_CAP], vy = new float[HARD_CAP];
    private final float[] life = new float[HARD_CAP], maxLife = new float[HARD_CAP];
    private final float[] size = new float[HARD_CAP], drag = new float[HARD_CAP];
    private final float[] phase = new float[HARD_CAP];
    private final int[] color = new int[HARD_CAP];
    private final boolean[] spark = new boolean[HARD_CAP];
    private int count;
    private float spawnDebt;
    private float time;

    public int count() { return count; }

    public void clear() { count = 0; }

    private static int cap() {
        ClientSettings s = WraithClient.settingsOrNull();
        return s == null ? 80 : Math.min(HARD_CAP, s.particleCap.getInt());
    }

    public static boolean enabled() {
        ClientSettings s = WraithClient.settingsOrNull();
        return s == null || s.particles.get();
    }

    private static float density() {
        ClientSettings s = WraithClient.settingsOrNull();
        return s == null ? 1f : s.particleDensity.getFloat();
    }

    private void spawn(float px, float py, float pvx, float pvy, float lifeS, float sz, float dr, int c, boolean isSpark) {
        if (count >= cap()) return;
        int i = count++;
        x[i] = px; y[i] = py; vx[i] = pvx; vy[i] = pvy;
        life[i] = 0f; maxLife[i] = lifeS; size[i] = sz; drag[i] = dr;
        color[i] = c; spark[i] = isSpark;
        phase[i] = ThreadLocalRandom.current().nextFloat() * 6.283f;
    }

    /**
     * Keeps a light field of motes drifting upward through a region.
     * @param perSecond base spawn rate before the density setting
     */
    public void ambient(float dt, float rx, float ry, float rw, float rh, float perSecond, int c) {
        if (!enabled()) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        spawnDebt += dt * perSecond * density();
        while (spawnDebt >= 1f) {
            spawnDebt -= 1f;
            float px = rx + r.nextFloat() * rw;
            float py = ry + rh * (0.25f + r.nextFloat() * 0.8f);
            spawn(px, py, (r.nextFloat() - 0.5f) * 4f, -(3f + r.nextFloat() * 7f), 3.5f + r.nextFloat() * 4f,
                    0.45f + r.nextFloat() * 0.75f, 0f, ColorUtil.mulAlpha(c, 0.35f + r.nextFloat() * 0.45f), false);
        }
        if (spawnDebt > 4f) spawnDebt = 4f;
    }

    /** A radial burst of sparks, e.g. when a module is switched on. */
    public void burst(float cx, float cy, int amount, int c, float speed) {
        if (!enabled()) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int n = Math.max(1, Math.round(amount * Math.min(1.5f, density())));
        for (int i = 0; i < n; i++) {
            double a = r.nextDouble() * Math.PI * 2;
            float s = speed * (0.45f + r.nextFloat() * 0.75f);
            spawn(cx, cy, (float) Math.cos(a) * s, (float) Math.sin(a) * s, 0.35f + r.nextFloat() * 0.35f,
                    0.5f + r.nextFloat() * 0.6f, 5.5f, c, true);
        }
    }

    public void update(float dt) {
        time += dt;
        for (int i = 0; i < count; i++) {
            life[i] += dt;
            if (life[i] >= maxLife[i]) {
                removeAt(i);
                i--;
                continue;
            }
            float d = (float) Math.exp(-drag[i] * dt);
            vx[i] *= d;
            vy[i] *= d;
            float sway = spark[i] ? 0f : (float) Math.sin(time * 0.9f + phase[i]) * 2.2f;
            x[i] += (vx[i] + sway) * dt;
            y[i] += vy[i] * dt;
        }
    }

    private void removeAt(int i) {
        int last = --count;
        if (i == last) return;
        x[i] = x[last]; y[i] = y[last]; vx[i] = vx[last]; vy[i] = vy[last];
        life[i] = life[last]; maxLife[i] = maxLife[last]; size[i] = size[last]; drag[i] = drag[last];
        phase[i] = phase[last]; color[i] = color[last]; spark[i] = spark[last];
    }

    public void render(DrawContext ctx) {
        if (count == 0) return;
        Render2D.batch(ctx, () -> {
            for (int i = 0; i < count; i++) {
                float f = life[i] / maxLife[i];
                float a = spark[i] ? (1f - f) * (1f - f) : Math.min(1f, f * 5f) * Math.min(1f, (1f - f) * 2.5f);
                if (a <= 0.01f) continue;
                int c = ColorUtil.mulAlpha(color[i], a);
                if (spark[i]) {
                    float len = Math.min(3.5f, (Math.abs(vx[i]) + Math.abs(vy[i])) * 0.04f);
                    float sp = (float) Math.sqrt(vx[i] * vx[i] + vy[i] * vy[i]);
                    if (sp > 0.01f && len > 0.3f) {
                        Render2D.line(ctx, x[i], y[i], x[i] - vx[i] / sp * len, y[i] - vy[i] / sp * len, size[i], c, true);
                    } else {
                        Render2D.circle(ctx, x[i], y[i], size[i] * 0.6f, c);
                    }
                } else {
                    Render2D.glowDot(ctx, x[i], y[i], size[i], size[i] * 2.2f, c);
                }
            }
        });
    }
}
