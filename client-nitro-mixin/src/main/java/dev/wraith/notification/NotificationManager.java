package dev.wraith.notification;

import dev.wraith.WraithClient;
import dev.wraith.font.FontManager;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.module.Module;
import dev.wraith.module.impl.client.NotificationsModule;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import dev.wraith.util.DeltaClock;
import dev.wraith.util.Log;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;

/** Queues and draws toast notifications that slide in from the screen edge. */
public final class NotificationManager {
    private static final float H_ONE = 20f, H_TWO = 28f, GAP = 4f, MARGIN = 6f;

    private final List<Notification> active = new ArrayList<>();
    private final DeltaClock clock = new DeltaClock();

    public NotificationManager() {
        Log.info("NotificationManager initialized");
    }

    private NotificationsModule settings() {
        WraithClient w = WraithClient.get();
        return w == null ? null : w.modules().get(NotificationsModule.class);
    }

    /** Removes every toast at once (panic). */
    public void clear() { active.clear(); }

    public void push(String title, String message, Icon icon, Notification.Kind kind) {
        NotificationsModule s = settings();
        if (s != null && !s.isEnabled() && kind != Notification.Kind.ERROR) return;
        if (s != null && s.silenceAll.get()) return;                       // silenced: nothing on screen
        float dur = s == null ? 2500f : s.duration.getFloat() * 1000f;
        if (kind == Notification.Kind.ERROR) dur = Math.max(dur, 4000f);
        // Wraith Nitro: the same toast again while it's up counts up on it (no new toast, no sound)
        if (s != null && s.stackRepeats.get()) {
            for (Notification n : active) {
                if (!n.leaving && n.kind == kind && n.title.equals(title) && java.util.Objects.equals(n.message, message)) {
                    n.count++;
                    n.age = 0f;
                    n.bump = 1f;
                    return;
                }
            }
        }
        // Replace an identical visible toast instead of stacking duplicates.
        for (Notification n : active) {
            if (!n.leaving && n.title.equals(title)) n.leave();
        }
        active.add(new Notification(title, message, icon, kind, dur));
        switch (kind) { // module on/off toasts are already heard through the module's own sound
            case INFO -> dev.wraith.gui.UiSounds.notify(0);
            case SUCCESS -> dev.wraith.gui.UiSounds.notify(1);
            case WARNING -> dev.wraith.gui.UiSounds.notify(2);
            case ERROR -> dev.wraith.gui.UiSounds.notify(3);
            default -> { }
        }
        int max = s == null ? 4 : s.maxVisible.getInt();
        int live = 0;
        for (int i = active.size() - 1; i >= 0; i--) {
            Notification n = active.get(i);
            if (n.leaving) continue;
            if (++live > max) n.leave();
        }
    }

    public void info(String title, String message) { push(title, message, Icon.INFO, Notification.Kind.INFO); }

    public void success(String title, String message) { push(title, message, Icon.CHECK, Notification.Kind.SUCCESS); }

    public void warn(String title, String message) { push(title, message, Icon.WARNING, Notification.Kind.WARNING); }

    public void error(String title, String message) { push(title, message, Icon.WARNING, Notification.Kind.ERROR); }

    public void moduleToggled(Module m, boolean on) {
        NotificationsModule s = settings();
        if (s != null && !s.onToggle.get()) return;
        push(m.getName(), on ? "Enabled" : "Disabled", m.getCategory().icon,
                on ? Notification.Kind.ENABLED : Notification.Kind.DISABLED);
    }

    private int kindColor(Theme t, Notification.Kind k) {
        return switch (k) {
            case SUCCESS -> t.success;
            case WARNING -> 0xFFFFC46B;
            case ERROR -> t.danger;
            case DISABLED -> t.textMuted;
            default -> t.accent;
        };
    }

    public void render(DrawContext ctx) {
        float dt = clock.tick();
        if (active.isEmpty()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        WraithClient w = WraithClient.get();
        w.themes().update();
        Theme t = w.themes().get();
        float gs = (float) mc.getWindow().getScaleFactor();
        Render2D.begin(gs);
        FontManager.setPhysicalScale(gs);
        float sw = mc.getWindow().getScaledWidth(), sh = mc.getWindow().getScaledHeight();
        NotificationsModule s = settings();
        boolean top = s != null && s.position.is("Top right");

        float cursor = top ? MARGIN : sh - MARGIN;
        for (int i = active.size() - 1; i >= 0; i--) {
            Notification n = active.get(i);
            n.age += dt * 1000f;
            n.bump = Math.max(0f, n.bump - dt * 4f);
            if (!n.leaving && n.age >= n.durationMs) n.leave();
            float h = n.message == null || n.message.isEmpty() ? H_ONE : H_TWO;
            float p = n.presence.get();
            float slot = (h + GAP) * Math.min(1f, Math.max(0f, n.leaving ? p : 1f));
            float targetY = top ? cursor : cursor - h;
            if (Float.isNaN(n.y.get())) n.y.set(targetY);
            n.y.update(targetY, dt);
            cursor += top ? slot : -slot;
        }
        active.removeIf(Notification::gone);

        for (Notification n : active) {
            try {
                draw(ctx, t, n, sw);
            } catch (RuntimeException ex) {
                Log.error("Notification failed to render", ex);
                active.clear();
                return;
            }
        }
    }

    private void draw(DrawContext ctx, Theme t, Notification n, float sw) {
        boolean two = n.message != null && !n.message.isEmpty();
        float h = two ? H_TWO : H_ONE;
        String times = n.count > 1 ? "x" + n.count : null;
        float timesW = times == null ? 0f : FontRenderer.width(times, FontStyle.SMALL) + 6f;
        float textW = Math.max(FontRenderer.width(n.title, FontStyle.BODY) + timesW, two ? FontRenderer.width(n.message, FontStyle.SMALL) : 0f);
        float wdt = Math.max(118f, Math.min(200f, textW + 36f));
        n.width = wdt;
        float p = n.presence.get();
        float x = sw - MARGIN - wdt + (1f - p) * (wdt + 16f);
        float y = n.y.get();
        float r = Ui.r(Ui.R_CARD);
        int accent = kindColor(t, n.kind);
        float life = Math.min(1f, n.age / n.durationMs);

        Render2D.pushAlpha(Math.min(1f, Math.max(0f, p)));
        Render2D.batch(ctx, () -> {
            Render2D.shadow(ctx, x, y, wdt, h, r, 10f, ColorUtil.withAlpha(0xFF000000, 0.35f));
            Render2D.roundGradient(ctx, x, y, wdt, h, r, ColorUtil.withAlpha(t.raised, 0.94f), ColorUtil.withAlpha(t.surface, 0.96f), true);
            Render2D.outline(ctx, x, y, wdt, h, r, 1f, ColorUtil.withAlpha(t.text, 0.10f), ColorUtil.withAlpha(t.text, 0.03f), true);
            // icon well
            float ic = h / 2f;
            Render2D.circle(ctx, x + 12f, y + ic, 7f, ColorUtil.withAlpha(accent, 0.14f));
            // progress hairline along the bottom
            float bw = (wdt - r * 2f) * (1f - life);
            if (bw > 0.5f) Render2D.rect(ctx, x + r, y + h - 1.25f, bw, 1f, ColorUtil.withAlpha(accent, 0.7f));
        });
        if (n.kind == Notification.Kind.ENABLED) GlowRenderer.dot(ctx, x + wdt - 8f, y + 7f, 1.3f, 3.5f, accent);
        IconRenderer.draw(ctx, n.icon, x + 7.5f, y + h / 2f - 4.5f, 9f, accent);
        float tx = x + 24f;
        if (times != null) { // the repeat count, popping as each one lands
            float ty = two ? y + 9.5f : y + h / 2f;
            float tw = FontRenderer.width(n.title, FontStyle.BODY);
            int tc = ColorUtil.lerp(accent, 0xFFFFFFFF, 0.5f * n.bump);
            FontRenderer.drawV(ctx, times, tx + tw + 5f, ty - n.bump * 1.5f, tc, FontStyle.SMALL);
        }
        if (two) {
            FontRenderer.drawV(ctx, n.title, tx, y + 9.5f, t.text, FontStyle.BODY);
            FontRenderer.drawV(ctx, n.message, tx, y + 19.5f, n.kind == Notification.Kind.ENABLED ? ColorUtil.lerp(t.textSecondary, accent, 0.5f) : t.textSecondary, FontStyle.SMALL);
        } else {
            FontRenderer.drawV(ctx, n.title, tx, y + h / 2f, t.text, FontStyle.BODY);
        }
        Render2D.popAlpha();
    }

    public boolean isEmpty() { return active.isEmpty(); }
}
