package dev.wraith.hud;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.wraith.animation.Animation;
import dev.wraith.animation.Ease;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import dev.wraith.setting.Setting;
import dev.wraith.theme.Theme;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A draggable HUD element. Position is stored as an anchor (a screen edge or centre on each
 * axis) plus an offset, so layouts survive window resizes and GUI scale changes.
 */
public abstract class HudElement {
    public static final float MARGIN = 4f;

    public enum AnchorX { LEFT, CENTER, RIGHT }

    public enum AnchorY { TOP, CENTER, BOTTOM }

    private final String id;
    private final String name;
    private final String description;
    private final Icon icon;

    public final BooleanSetting visible;
    public final NumberSetting scale = new NumberSetting("Scale", "Size of this element", 1.0, 0.5, 2.0, 0.05).suffix("x");

    private final List<Setting<?>> own = new ArrayList<>();
    private List<Setting<?>> all;

    private AnchorX anchorX;
    private AnchorY anchorY;
    private float offsetX, offsetY;
    private final AnchorX defAX;
    private final AnchorY defAY;
    private final float defX, defY;

    /** Unscaled content size, refreshed by {@link #measure}. */
    protected float width = 40f, height = 12f;

    public final Animation fade;

    protected HudElement(String id, String name, String description, Icon icon, boolean defaultVisible,
                         AnchorX ax, AnchorY ay, float ox, float oy) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.icon = icon;
        this.visible = new BooleanSetting("Visible", "Show this element on the HUD", defaultVisible);
        this.anchorX = this.defAX = ax;
        this.anchorY = this.defAY = ay;
        this.offsetX = this.defX = ox;
        this.offsetY = this.defY = oy;
        this.fade = new Animation(defaultVisible ? 1f : 0f, 220f, Ease.OUT_CUBIC);
    }

    protected <S extends Setting<?>> S add(S s) {
        own.add(s);
        all = null;
        return s;
    }

    public String getId() { return id; }

    public String getName() { return name; }

    public String getDescription() { return description; }

    public Icon getIcon() { return icon; }

    /** Element settings for the GUI (visibility is handled by the card's switch). */
    public List<Setting<?>> getSettings() {
        if (all == null) {
            List<Setting<?>> l = new ArrayList<>(own);
            l.add(scale);
            all = Collections.unmodifiableList(l);
        }
        return all;
    }

    public List<Setting<?>> getOwnSettings() { return own; }

    public boolean isVisible() { return visible.get(); }

    public void setVisible(boolean v) { visible.set(v); }

    /** Update {@link #width}/{@link #height} for the current content. */
    public abstract void measure(boolean editor);

    /** Draw at the origin; the manager has already translated and scaled. */
    public abstract void render(DrawContext ctx, Theme t, float dt, boolean editor);

    public void tick() {}

    public float scaledWidth() { return width * scale.getFloat(); }

    public float scaledHeight() { return height * scale.getFloat(); }

    public float getX(float screenW) {
        float w = scaledWidth();
        float x = switch (anchorX) {
            case LEFT -> MARGIN + offsetX;
            case CENTER -> (screenW - w) / 2f + offsetX;
            case RIGHT -> screenW - MARGIN - w + offsetX;
        };
        return Math.max(0f, Math.min(screenW - w, x));
    }

    public float getY(float screenH) {
        float h = scaledHeight();
        float y = switch (anchorY) {
            case TOP -> MARGIN + offsetY;
            case CENTER -> (screenH - h) / 2f + offsetY;
            case BOTTOM -> screenH - MARGIN - h + offsetY;
        };
        return Math.max(0f, Math.min(screenH - h, y));
    }

    public AnchorX getAnchorX() { return anchorX; }

    public AnchorY getAnchorY() { return anchorY; }

    /** True if the element sits on the right half, so content should align right. */
    public boolean alignRight(float screenW) { return getX(screenW) + scaledWidth() / 2f > screenW / 2f + 1f; }

    /** Moves the element to an absolute position, picking the nearest anchor on each axis. */
    public void setPosition(float x, float y, float screenW, float screenH) {
        float w = scaledWidth(), h = scaledHeight();
        x = Math.max(0f, Math.min(screenW - w, x));
        y = Math.max(0f, Math.min(screenH - h, y));
        float cx = (x + w / 2f) / screenW, cy = (y + h / 2f) / screenH;
        anchorX = cx < 1f / 3f ? AnchorX.LEFT : cx > 2f / 3f ? AnchorX.RIGHT : AnchorX.CENTER;
        anchorY = cy < 1f / 3f ? AnchorY.TOP : cy > 2f / 3f ? AnchorY.BOTTOM : AnchorY.CENTER;
        offsetX = switch (anchorX) {
            case LEFT -> x - MARGIN;
            case CENTER -> x - (screenW - w) / 2f;
            case RIGHT -> x - (screenW - MARGIN - w);
        };
        offsetY = switch (anchorY) {
            case TOP -> y - MARGIN;
            case CENTER -> y - (screenH - h) / 2f;
            case BOTTOM -> y - (screenH - MARGIN - h);
        };
    }

    public void resetPosition() {
        anchorX = defAX;
        anchorY = defAY;
        offsetX = defX;
        offsetY = defY;
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("anchor_x", anchorX.name());
        o.addProperty("anchor_y", anchorY.name());
        o.addProperty("x", offsetX);
        o.addProperty("y", offsetY);
        o.add("visible", visible.toJson());
        JsonObject s = new JsonObject();
        for (Setting<?> st : getSettings()) s.add(key(st), st.toJson());
        o.add("settings", s);
        return o;
    }

    public void fromJson(JsonObject o) {
        try {
            if (o.has("anchor_x")) anchorX = AnchorX.valueOf(o.get("anchor_x").getAsString());
            if (o.has("anchor_y")) anchorY = AnchorY.valueOf(o.get("anchor_y").getAsString());
            if (o.has("x")) offsetX = o.get("x").getAsFloat();
            if (o.has("y")) offsetY = o.get("y").getAsFloat();
        } catch (RuntimeException e) {
            resetPosition();
        }
        visible.fromJson(o.get("visible"));
        fade.set(visible.get() ? 1f : 0f);
        if (o.has("settings") && o.get("settings").isJsonObject()) {
            JsonObject s = o.getAsJsonObject("settings");
            for (Setting<?> st : getSettings()) {
                JsonElement e = s.get(key(st));
                if (e != null) st.fromJson(e);
            }
        }
    }

    private static String key(Setting<?> s) { return s.getName().toLowerCase().replace(' ', '_'); }
}
