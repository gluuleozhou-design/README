package dev.wraith.notification;

import dev.wraith.animation.Animation;
import dev.wraith.animation.Ease;
import dev.wraith.animation.Smooth;
import dev.wraith.render.Icon;

/** One toast. Created through {@link NotificationManager}. */
public final class Notification {
    public enum Kind { INFO, SUCCESS, WARNING, ERROR, ENABLED, DISABLED }

    public final String title;
    public final String message;
    public final Icon icon;
    public final Kind kind;
    final float durationMs;
    float age;
    boolean leaving;
    final Animation presence = new Animation(0f, 380f, Ease.OUT_BACK);
    final Smooth y = new Smooth(Float.NaN, 14f);
    float width;
    /** Wraith Nitro's Stack repeats: how many times this one has come in while showing, and a pop when it does. */
    int count = 1;
    float bump;

    Notification(String title, String message, Icon icon, Kind kind, float durationMs) {
        this.title = title;
        this.message = message;
        this.icon = icon;
        this.kind = kind;
        this.durationMs = durationMs;
        presence.play(0f, 1f);
    }

    void leave() {
        if (leaving) return;
        leaving = true;
        presence.animateTo(0f, 240f, Ease.IN_CUBIC);
    }

    boolean gone() { return leaving && presence.isDone(); }
}
