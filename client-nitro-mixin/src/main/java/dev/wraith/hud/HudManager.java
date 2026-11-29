package dev.wraith.hud;

import com.google.gson.JsonObject;
import dev.wraith.WraithClient;
import dev.wraith.font.FontManager;
import dev.wraith.hud.elements.ArrayListElement;
import dev.wraith.hud.elements.CoordinatesElement;
import dev.wraith.hud.elements.FpsElement;
import dev.wraith.hud.elements.PingElement;
import dev.wraith.hud.elements.SpeedElement;
import dev.wraith.hud.elements.WatermarkElement;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.util.DeltaClock;
import dev.wraith.util.Log;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Owns the HUD elements and draws them, either in game or inside the HUD editor. */
public final class HudManager {
    private final List<HudElement> elements = new ArrayList<>();
    public final WatermarkElement watermark = add(new WatermarkElement());
    public final FpsElement fps = add(new FpsElement());
    public final PingElement ping = add(new PingElement());
    public final ArrayListElement arrayList = add(new ArrayListElement());
    public final SpeedElement speed = add(new SpeedElement());
    public final CoordinatesElement coordinates = add(new CoordinatesElement());
    public final dev.wraith.hud.elements.TrackerElement tracker = add(new dev.wraith.hud.elements.TrackerElement());
    public final dev.wraith.hud.elements.BasesElement bases = add(new dev.wraith.hud.elements.BasesElement());
    public final dev.wraith.hud.elements.ModelElement model = add(new dev.wraith.hud.elements.ModelElement());

    private final DeltaClock clock = new DeltaClock();
    private boolean failed;

    public HudManager() {
        Log.info("HudManager initialized ({} elements)", elements.size());
    }

    private <E extends HudElement> E add(E e) {
        elements.add(e);
        return e;
    }

    public List<HudElement> getElements() { return Collections.unmodifiableList(elements); }

    public HudElement find(String id) {
        for (HudElement e : elements) if (e.getId().equals(id)) return e;
        return null;
    }

    public void tick() {
        for (HudElement e : elements) {
            try {
                e.tick();
            } catch (RuntimeException ex) {
                Log.error("HUD element " + e.getId() + " failed to tick", ex);
            }
        }
    }

    public void resetPositions() {
        for (HudElement e : elements) e.resetPosition();
        WraithClient.get().config().markDirty();
    }

    /**
     * Draws every element. In editor mode hidden elements are drawn faintly so they can be
     * found and switched back on.
     */
    public void render(DrawContext ctx, boolean editor) {
        float dt = clock.tick();
        if (failed && !editor) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        WraithClient w = WraithClient.get();
        w.themes().update();
        Theme t = w.themes().get();
        float gs = (float) mc.getWindow().getScaleFactor();
        float sw = mc.getWindow().getScaledWidth(), sh = mc.getWindow().getScaledHeight();
        Render2D.begin(gs);
        MatrixStack ms = ctx.getMatrices();
        for (HudElement e : elements) {
            e.fade.animateTo(e.isVisible() ? 1f : 0f);
            float a = e.fade.get();
            if (editor) a = Math.max(a, 0.3f);
            if (a <= 0.004f) continue;
            try {
                e.measure(editor);
                if (e == arrayList) arrayList.setAlignRight(e.alignRight(sw));
                float x = e.getX(sw), y = e.getY(sh);
                float s = e.scale.getFloat();
                ms.push();
                ms.translate(x, y, 0f);
                ms.scale(s, s, 1f);
                Render2D.setPhysicalScale(gs * s);
                FontManager.setPhysicalScale(gs * s);
                Render2D.pushAlpha(a);
                try {
                    e.render(ctx, t, dt, editor);
                } finally {
                    Render2D.popAlpha();
                    ms.pop();
                }
            } catch (RuntimeException ex) {
                Log.error("HUD element " + e.getId() + " failed to render; hiding the HUD until restart", ex);
                failed = true;
                return;
            }
        }
        Render2D.setPhysicalScale(gs);
        FontManager.setPhysicalScale(gs);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        for (HudElement e : elements) o.add(e.getId(), e.toJson());
        return o;
    }

    public void fromJson(JsonObject o) {
        if (o == null) return;
        for (HudElement e : elements) {
            if (o.has(e.getId()) && o.get(e.getId()).isJsonObject()) e.fromJson(o.getAsJsonObject(e.getId()));
        }
    }
}
