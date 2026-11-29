package dev.wraith.render;

import dev.wraith.WraithClient;
import dev.wraith.config.ClientSettings;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

import java.util.concurrent.ThreadLocalRandom;

/**
 * The menu's living backdrop, matched to the theme (same idea as the launcher):
 * Void gets a slow starfield with the odd shooting star, Blood Moon soft rising embers under a
 * breathing blood moon and a low red mist,
 * Emerald fireflies, Ice falling snow. Other themes keep the drifting motes.
 *
 * Positions are kept relative to the region, so moving the window moves the sky with it.
 * Fixed arrays, nothing allocated per frame; respects the particle on/off and density settings.
 */
public final class ThemeAmbience {
    public enum Mode { STARS, EMBERS, FIREFLIES, SNOW, GOLD, MOTES }

    private static final int CAP = 170;
    private static final int SHOT_CAP = 3;

    private final float[] x = new float[CAP], y = new float[CAP], vx = new float[CAP], vy = new float[CAP];
    private final float[] size = new float[CAP], phase = new float[CAP], speed = new float[CAP], depth = new float[CAP];
    private int count;

    private final float[] sx = new float[SHOT_CAP], sy = new float[SHOT_CAP], sdx = new float[SHOT_CAP], sdy = new float[SHOT_CAP];
    private final float[] sv = new float[SHOT_CAP], slife = new float[SHOT_CAP], smax = new float[SHOT_CAP], slen = new float[SHOT_CAP];
    private final boolean[] sbright = new boolean[SHOT_CAP];
    private int shots;
    private float nextShot = 2.5f;

    private final ParticleSystem motes = new ParticleSystem();
    private Mode mode = null;
    private float time, fade, lastW, lastH;

    public static Mode modeFor(String theme) {
        if (theme == null) return Mode.MOTES;
        return switch (theme) {
            case "Void" -> Mode.STARS;
            case "Blood Moon" -> Mode.EMBERS;
            case "Emerald" -> Mode.FIREFLIES;
            case "Ice" -> Mode.SNOW;
            case "Gilded Obsidian" -> Mode.GOLD;
            default -> Mode.MOTES;
        };
    }

    /** The theme the player picked (the live theme is a blended copy that keeps the first one's name). */
    private static String pickedTheme(Theme fallback) {
        WraithClient w = WraithClient.get();
        if (w != null && w.themes() != null && w.themes().getTarget() != null) return w.themes().getTarget().name;
        return fallback == null ? "" : fallback.name;
    }

    private static float density() {
        ClientSettings s = WraithClient.settingsOrNull();
        return s == null ? 1f : Math.max(0.2f, s.particleDensity.getFloat());
    }

    private static float r() { return ThreadLocalRandom.current().nextFloat(); }

    private static float rand(float a, float b) { return a + r() * (b - a); }

    private void rebuild(Mode m, float w, float h) {
        mode = m;
        count = 0;
        shots = 0;
        fade = 0f;
        lastW = w;
        lastH = h;
        motes.clear();
        float area = Math.min(1.5f, (w * h) / (420f * 270f)) * density();
        int n = switch (m) {
            case STARS -> Math.round(95 * area);
            case EMBERS -> Math.round(55 * area);
            case FIREFLIES -> Math.round(22 * area);
            case SNOW -> Math.round(80 * area);
            case GOLD -> Math.round(26 * area); // a few flakes drifting, like the launcher's: the gold is the lining's
            case MOTES -> 0;
        };
        n = Math.min(CAP, n);
        for (int i = 0; i < n; i++) spawn(i, w, h, true);
        count = n;
        nextShot = rand(1.5f, 3.5f);
    }

    private void spawn(int i, float w, float h, boolean anywhere) {
        depth[i] = rand(0.25f, 1f);
        phase[i] = rand(0f, 6.283f);
        switch (mode) {
            case STARS -> {
                x[i] = r() * w; y[i] = r() * h;
                size[i] = r() < 0.08f ? rand(0.75f, 1.05f) : rand(0.22f, 0.6f);
                speed[i] = rand(0.4f, 2.2f);
            }
            case EMBERS -> {
                x[i] = r() * w; y[i] = anywhere ? r() * h : h + rand(2f, 10f);
                vy[i] = -rand(7f, 22f); vx[i] = rand(-2.5f, 2.5f);
                size[i] = rand(0.35f, 0.95f); speed[i] = rand(6f, 14f);
            }
            case FIREFLIES -> {
                x[i] = r() * w; y[i] = r() * h;
                vx[i] = rand(0.08f, 0.22f); vy[i] = rand(0.06f, 0.18f); // wander speeds
                size[i] = rand(0.55f, 0.9f); speed[i] = rand(2.6f, 5.5f); // glow period
            }
            case SNOW -> {
                x[i] = r() * w; y[i] = anywhere ? r() * h : -4f;
                vy[i] = 3.5f + depth[i] * 13f;
                size[i] = 0.25f + depth[i] * 0.8f; speed[i] = rand(0.4f, 1.2f);
            }
            case GOLD -> {          // a flake of gold leaf, turning as it falls
                x[i] = r() * w; y[i] = anywhere ? r() * h : -4f;
                vy[i] = 2.2f + depth[i] * 6.5f; vx[i] = rand(-1.8f, 1.8f); // spin
                size[i] = 0.45f + depth[i] * 1.05f; speed[i] = rand(0.5f, 1.2f);
            }
            default -> { }
        }
    }

    private void shoot(float w, float h) {
        if (shots >= SHOT_CAP) return;
        int i = shots++;
        double ang = Math.toRadians(rand(150f, 165f)); // drifting down-left
        sbright[i] = r() < 0.25f;
        sx[i] = rand(0.35f, 1.05f) * w;
        sy[i] = rand(-0.06f, 0.4f) * h;
        sdx[i] = (float) Math.cos(ang);
        sdy[i] = (float) Math.sin(ang);
        sv[i] = rand(85f, 140f);
        slife[i] = 0f;
        smax[i] = rand(1.1f, 1.7f);
        slen[i] = sbright[i] ? rand(70f, 100f) : rand(45f, 70f);
    }

    public void tick(float dt, float rx, float ry, float rw, float rh, Theme t) {
        Mode m = modeFor(pickedTheme(t));
        if (m != mode || Math.abs(rw - lastW) > 1f || Math.abs(rh - lastH) > 1f) rebuild(m, rw, rh);
        if (!ParticleSystem.enabled()) return;
        time += dt;
        fade = Math.min(1f, fade + dt * 1.5f);
        if (mode == Mode.MOTES) {
            motes.ambient(dt, rx, ry, rw, rh, 5f, t.glow);
            motes.update(dt);
            return;
        }
        for (int i = 0; i < count; i++) {
            switch (mode) {
                case STARS -> {
                    x[i] -= (0.6f + 1.8f * depth[i]) * dt;
                    if (x[i] < -2f) { x[i] = rw + 2f; y[i] = r() * rh; }
                }
                case EMBERS -> {
                    y[i] += vy[i] * dt;
                    x[i] += (vx[i] + (float) Math.sin(time * 1.3f + phase[i]) * 3f) * dt;
                    if (y[i] < -4f) spawn(i, rw, rh, false);
                }
                case FIREFLIES -> { /* positions are computed from time when drawing */ }
                case SNOW -> {
                    y[i] += vy[i] * dt;
                    x[i] += ((float) Math.sin(time * speed[i] + phase[i]) * 4f * depth[i] - 1.2f) * dt;
                    if (y[i] > rh + 4f) spawn(i, rw, rh, false);
                    if (x[i] < -4f) x[i] = rw + 4f;
                }
                case GOLD -> {
                    y[i] += vy[i] * dt;
                    x[i] += (float) Math.sin(time * speed[i] + phase[i]) * 3.5f * depth[i] * dt;
                    if (y[i] > rh + 4f) spawn(i, rw, rh, false);
                }
                default -> { }
            }
        }
        if (mode == Mode.GOLD) {
            nextShot -= dt;
            if (nextShot <= 0f && shots < SHOT_CAP) {
                int i = shots++;
                sx[i] = r() * rw; sy[i] = r() * rh; slife[i] = 0f; smax[i] = rand(0.9f, 1.5f); slen[i] = rand(2.4f, 4.6f);
                nextShot = rand(0.6f, 1.8f);
            }
            for (int i = 0; i < shots; i++) {
                slife[i] += dt;
                if (slife[i] >= smax[i]) {
                    int last = --shots;
                    if (i != last) { sx[i] = sx[last]; sy[i] = sy[last]; slife[i] = slife[last]; smax[i] = smax[last]; slen[i] = slen[last]; }
                    i--;
                }
            }
        }
        if (mode == Mode.STARS) {
            nextShot -= dt;
            if (nextShot <= 0f) { shoot(rw, rh); nextShot = rand(4f, 9f); }
            for (int i = 0; i < shots; i++) {
                slife[i] += dt;
                sx[i] += sdx[i] * sv[i] * dt;
                sy[i] += sdy[i] * sv[i] * dt;
                if (slife[i] >= smax[i]) {
                    int last = --shots;
                    if (i != last) {
                        sx[i] = sx[last]; sy[i] = sy[last]; sdx[i] = sdx[last]; sdy[i] = sdy[last];
                        sv[i] = sv[last]; slife[i] = slife[last]; smax[i] = smax[last]; slen[i] = slen[last]; sbright[i] = sbright[last];
                    }
                    i--;
                }
            }
        }
    }

    public void render(DrawContext ctx, float rx, float ry, float rw, float rh, Theme t) {
        if (!ParticleSystem.enabled()) return;
        if (mode == Mode.MOTES) { motes.render(ctx); return; }
        if (count == 0 && shots == 0) return;
        final float a0 = fade;
        final int glow = t.glow;
        final int pale = ColorUtil.lerp(t.accent, 0xFFFFFFFF, 0.7f);
        Render2D.batch(ctx, () -> {
            if (mode == Mode.EMBERS) { // the blood moon itself: a soft red halo high in the corner, breathing slowly; mist along the floor
                float breathe = 0.75f + 0.25f * (float) Math.sin(time * 0.45f);
                float mx = rx + rw * 0.84f, my = ry + rh * 0.12f, mr = Math.min(rw, rh);
                Render2D.glowDot(ctx, mx, my, mr * 0.03f, mr * 0.55f, ColorUtil.withAlpha(t.accentDeep, 0.10f * breathe * a0));
                Render2D.glowDot(ctx, mx, my, mr * 0.02f, mr * 0.18f, ColorUtil.withAlpha(t.accent, 0.08f * breathe * a0));
                for (int k = 0; k < 3; k++) {
                    float wx = rx + ((time * (6f + 3f * k) + k * rw * 0.37f) % (rw * 1.4f)) - rw * 0.2f;
                    Render2D.glowDot(ctx, wx, ry + rh * (0.9f - 0.05f * k), 1f, rh * 0.22f, ColorUtil.withAlpha(t.accentDeep, (0.035f + 0.015f * (float) Math.sin(time * 0.4f + k)) * a0));
                }
            }
            for (int i = 0; i < count; i++) {
                float px = rx + x[i], py = ry + y[i];
                switch (mode) {
                    case STARS -> {
                        float tw = 0.5f + 0.5f * (float) Math.sin(time * speed[i] + phase[i]);
                        float a = (0.15f + 0.7f * tw * tw) * a0;
                        int c = ColorUtil.mulAlpha(i % 3 == 0 ? pale : i % 3 == 1 ? 0xFFFFFFFF : glow, a);
                        if (size[i] > 0.7f) {
                            Render2D.glowDot(ctx, px, py, size[i] * 0.7f, 2.6f, c);
                            if (tw > 0.8f) { // a glint cross on the brightest moments
                                float l = size[i] * 4f * tw;
                                int cc = ColorUtil.mulAlpha(c, (tw - 0.8f) * 4f);
                                Render2D.line(ctx, px - l, py, px + l, py, 0.35f, cc, false);
                                Render2D.line(ctx, px, py - l, px, py + l, 0.35f, cc, false);
                            }
                        } else {
                            Render2D.circle(ctx, px, py, size[i], c);
                        }
                    }
                    case EMBERS -> {
                        float flick = 0.55f + 0.45f * (float) (Math.sin(time * speed[i] + phase[i]) * Math.sin(time * speed[i] * 0.37f + 1.3f));
                        float life = Math.min(1f, (rh - y[i]) / 40f) * Math.min(1f, y[i] / 50f + 0.2f);
                        float heat = Math.max(0f, Math.min(1f, y[i] / rh));
                        int c = ColorUtil.lerp(t.accent, 0xFFFFE2E5, heat * 0.45f); // rose-white when fresh, the theme's red as they cool
                        Render2D.glowDot(ctx, px, py, size[i], 2.2f, ColorUtil.mulAlpha(c, Math.max(0.15f, flick) * 0.85f * life * a0));
                    }
                    case FIREFLIES -> {
                        float fx = rx + x[i] + (float) (Math.sin(time * vx[i] * 6f + phase[i]) * 22f + Math.sin(time * vy[i] * 9f) * 9f);
                        float fy = ry + y[i] + (float) (Math.cos(time * vy[i] * 6f + phase[i]) * 15f + Math.sin(time * vx[i] * 7f) * 6f);
                        float cyc = ((time + phase[i]) % speed[i]) / speed[i];
                        float lit = cyc < 0.45f ? (float) Math.sin(cyc / 0.45f * Math.PI) : 0f;
                        int c = ColorUtil.lerp(glow, 0xFFDCFFB4, 0.35f);
                        Render2D.glowDot(ctx, fx, fy, size[i] * (0.6f + 0.4f * lit), 1f + 4f * lit, ColorUtil.mulAlpha(c, (0.06f + 0.6f * lit) * a0));
                    }
                    case GOLD -> {
                        float turn = time * vx[i] + phase[i];
                        float k = Math.abs((float) Math.cos(turn * 1.3f));            // facing you: it flashes
                        int c = ColorUtil.lerp(0xFF96681E, 0xFFFFF4CD, (float) Math.pow(k, 2.6));
                        float a = (0.25f + 0.6f * depth[i]) * (0.55f + 0.45f * k) * a0;
                        float hw = size[i], hh = size[i] * 0.6f * Math.max(0.15f, k);
                        float ca = (float) Math.cos(turn * 0.5f), sa = (float) Math.sin(turn * 0.5f);
                        int cc = ColorUtil.mulAlpha(c, a);
                        Render2D.quad4(ctx, px - hw * ca + hh * sa, py - hw * sa - hh * ca, cc, px + hw * ca + hh * sa, py + hw * sa - hh * ca, cc,
                                px + hw * ca - hh * sa, py + hw * sa + hh * ca, cc, px - hw * ca - hh * sa, py - hw * sa + hh * ca, cc);
                        if (k > 0.94f && depth[i] > 0.5f) Render2D.glowDot(ctx, px, py, 0.4f, 3f, ColorUtil.mulAlpha(0xFFFFECB4, (k - 0.94f) * 16f * 0.6f * a0));
                    }
                    case SNOW -> {
                        int c = ColorUtil.mulAlpha(0xFFEBF5FF, (0.2f + 0.6f * depth[i]) * a0);
                        if (depth[i] > 0.75f) Render2D.glowDot(ctx, px, py, size[i] * 0.6f, 1.6f, c);
                        else Render2D.circle(ctx, px, py, size[i] * 0.6f, c);
                    }
                    default -> { }
                }
            }
            if (mode == Mode.GOLD) { // flares on the obsidian
                for (int i = 0; i < shots; i++) {
                    float tw = (float) Math.sin(Math.PI * slife[i] / smax[i]);
                    float px = rx + sx[i], py = ry + sy[i], l = slen[i] * (0.6f + 0.8f * tw);
                    Render2D.star(ctx, px, py, l, l * 0.12f, 4, 0f, ColorUtil.mulAlpha(0xFFFFF0C8, 0.9f * tw * a0));
                    Render2D.glowDot(ctx, px, py, 0.5f, 3f, ColorUtil.mulAlpha(glow, 0.5f * tw * a0));
                }
                return;
            }
            // shooting stars: a tapered, fading tail behind a soft head
            for (int i = 0; i < shots; i++) {
                float f = slife[i] / smax[i];
                float a = (f < 0.15f ? f / 0.15f : f > 0.7f ? (1f - f) / 0.3f : 1f) * a0;
                float hx = rx + sx[i], hy = ry + sy[i];
                int seg = 10;
                for (int k = 0; k < seg; k++) {
                    float k0 = k / (float) seg, k1 = (k + 1) / (float) seg;
                    float x0 = hx - sdx[i] * slen[i] * k0, y0 = hy - sdy[i] * slen[i] * k0;
                    float x1 = hx - sdx[i] * slen[i] * k1, y1 = hy - sdy[i] * slen[i] * k1;
                    float fall = (float) Math.pow(1f - k0, 1.6f);
                    int c = ColorUtil.lerp(0xFFFFFFFF, glow, k0);
                    Render2D.line(ctx, x0, y0, x1, y1, (sbright[i] ? 0.9f : 0.65f) * (1f - k0 * 0.7f), ColorUtil.mulAlpha(c, a * fall), true);
                }
                Render2D.glowDot(ctx, hx, hy, sbright[i] ? 0.8f : 0.6f, sbright[i] ? 3.6f : 2.6f, ColorUtil.mulAlpha(pale, a));
            }
        });
    }
}
