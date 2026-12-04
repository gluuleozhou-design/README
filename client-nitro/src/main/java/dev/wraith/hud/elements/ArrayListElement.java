package dev.wraith.hud.elements;

import dev.wraith.WraithClient;
import dev.wraith.animation.Animation;
import dev.wraith.animation.Ease;
import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.hud.HudElement;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.render.Render2D;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.theme.Theme;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Animated list of enabled modules: rows slide in and out and re-sort smoothly. */
public final class ArrayListElement extends HudElement {
    private static final float ROW = 11f;
    private static final float PAD_X = 4f;

    public final ModeSetting colors = add(new ModeSetting("Colours", "How rows are tinted", "Wave", "Wave", "Gradient", "Static"));
    public final BooleanSetting suffixes = add(new BooleanSetting("Suffixes", "Show each module's mode after its name", true));
    public final BooleanSetting bar = add(new BooleanSetting("Accent bar", "Thin coloured bar beside each row", true));
    public final BooleanSetting background = add(new BooleanSetting("Background", "Dark backing behind rows", true));
    public final BooleanSetting clientModules = add(new BooleanSetting("Client modules", "Also list Wraith's own modules", false));
    public final BooleanSetting hideVisuals = add(nitro(new BooleanSetting("Hide visuals", "Leave Render modules (ESP, Fullbright, Freelook...) out of the list", false)));
    public final ModeSetting sort = add(nitro(new ModeSetting("Sort", "Row order: widest first, by name, or grouped by category", "Width", "Width", "Name", "Category")));
    public final BooleanSetting flash = add(nitro(new BooleanSetting("Flash on enable", "A row lights up for a moment as its module turns on", true)));

    /** A setting that's new in Wraith Nitro (the menu marks it with a flame). */
    private static <S extends dev.wraith.setting.Setting<?>> S nitro(S s) {
        s.markNitro();
        return s;
    }

    private final Map<Module, Row> rows = new IdentityHashMap<>();
    private final List<Row> order = new ArrayList<>();
    private float time;
    private boolean alignRight = true;

    private static final class Row {
        final Module module;
        final Animation slide = new Animation(0f, 260f, Ease.OUT_CUBIC);
        final Smooth y = new Smooth(-1f, 16f);
        String label = "";
        String suffix;
        float w;
        float flash;

        Row(Module m) { module = m; }
    }

    public ArrayListElement() {
        super("arraylist", "Module list", "Enabled modules, sorted by width", Icon.LAYOUT, true, AnchorX.RIGHT, AnchorY.TOP, 0f, 0f);
    }

    public void setAlignRight(boolean right) { this.alignRight = right; }

    private boolean shouldShow(Module m) {
        if (!m.isToggleable() || !m.isEnabled() || !m.showInArrayList.get()) return false;
        if (hideVisuals.get() && m.getCategory() == Category.RENDER) return false;
        return clientModules.get() || m.getCategory() != Category.CLIENT;
    }

    private void sync() {
        WraithClient w = WraithClient.get();
        if (w == null) return;
        for (Module m : w.modules().getModules()) {
            boolean show = shouldShow(m);
            Row r = rows.get(m);
            if (show && r == null) {
                r = new Row(m);
                rows.put(m, r);
                order.add(r);
            }
            if (r != null && show && r.slide.getTarget() == 0f && flash.get()) r.flash = 1f; // turned (back) on
            if (r != null) r.slide.animateTo(show ? 1f : 0f);
        }
        order.removeIf(r -> {
            boolean gone = r.slide.getTarget() == 0f && r.slide.get() <= 0.001f;
            if (gone) rows.remove(r.module);
            return gone;
        });
        for (Row r : order) {
            r.label = r.module.getName();
            r.suffix = suffixes.get() ? r.module.getSuffix() : null;
            r.w = FontRenderer.width(r.label, FontStyle.BODY)
                    + (r.suffix != null ? 4f + FontRenderer.width(r.suffix, FontStyle.SMALL) : 0f) + PAD_X * 2f + (bar.get() ? 2f : 0f);
        }
        switch (sort.get()) {
            case "Name" -> order.sort(Comparator.comparing(r -> r.label));
            case "Category" -> order.sort(Comparator.<Row>comparingInt(r -> r.module.getCategory().ordinal()).thenComparingDouble(r -> -r.w).thenComparing(r -> r.label));
            default -> order.sort(Comparator.<Row>comparingDouble(r -> -r.w).thenComparing(r -> r.label));
        }
    }

    @Override
    public void measure(boolean editor) {
        sync();
        float max = 0f, h = 0f;
        for (Row r : order) {
            float s = r.slide.get();
            if (r.slide.getTarget() > 0f) max = Math.max(max, r.w);
            h += ROW * s;
        }
        if (editor && order.isEmpty()) {
            max = 64f;
            h = ROW * 2f;
        }
        width = Math.max(24f, max);
        height = Math.max(ROW, h);
    }

    @Override
    public void render(DrawContext ctx, Theme t, float dt, boolean editor) {
        time += dt;
        if (order.isEmpty()) {
            if (editor) {
                Render2D.round(ctx, 0, 0, width, height, 3f, ColorUtil.withAlpha(t.surface, 0.5f));
                FontRenderer.drawCentered(ctx, "Module list", width / 2f, height / 2f, t.textMuted, FontStyle.SMALL);
            }
            return;
        }
        float target = 0f;
        for (int i = 0; i < order.size(); i++) {
            Row r = order.get(i);
            r.flash = Math.max(0f, r.flash - dt * 1.6f);
            if (r.y.get() < 0f) r.y.set(target);
            r.y.update(target, dt);
            target += ROW * r.slide.get();
        }
        // Geometry pass (one draw call), then text.
        Render2D.batch(ctx, () -> {
            for (int i = 0; i < order.size(); i++) {
                Row r = order.get(i);
                float s = r.slide.get();
                if (s <= 0.01f) continue;
                float x = rowX(r, s);
                float y = r.y.get();
                int c = rowColor(t, i);
                Render2D.pushAlpha(s);
                if (background.get()) {
                    Render2D.rect(ctx, x, y, r.w, ROW, ColorUtil.withAlpha(t.background, 0.62f));
                }
                if (r.flash > 0.01f) { // lit as it turns on, fading out
                    float f = r.flash * r.flash;
                    Render2D.rect(ctx, x, y, r.w, ROW, ColorUtil.withAlpha(t.glow, 0.38f * f));
                }
                if (bar.get()) {
                    float bx = alignRight ? x + r.w - 1.5f : x;
                    Render2D.rect(ctx, bx, y, 1.5f, ROW, c);
                }
                Render2D.popAlpha();
            }
        });
        for (int i = 0; i < order.size(); i++) {
            Row r = order.get(i);
            float s = r.slide.get();
            if (s <= 0.01f) continue;
            float x = rowX(r, s) + PAD_X + (bar.get() && !alignRight ? 2f : 0f);
            float cy = r.y.get() + ROW / 2f;
            Render2D.pushAlpha(s);
            int tc = r.flash > 0.01f ? ColorUtil.lerp(rowColor(t, i), 0xFFFFFFFF, 0.7f * r.flash) : rowColor(t, i);
            float nw = FontRenderer.drawV(ctx, r.label, x, cy, tc, FontStyle.BODY);
            if (r.suffix != null) FontRenderer.drawV(ctx, r.suffix, x + nw + 4f, cy, t.textMuted, FontStyle.SMALL);
            Render2D.popAlpha();
        }
    }

    private float rowX(Row r, float s) {
        float slideOff = (1f - s) * (r.w + 8f);
        return alignRight ? width - r.w + slideOff : -slideOff;
    }

    private int rowColor(Theme t, int i) {
        return switch (colors.get()) {
            case "Static" -> t.accent;
            case "Gradient" -> ColorUtil.lerp(t.accent, t.accentDeep, Math.min(1f, i / 8f));
            default -> ColorUtil.lerp(t.accent, t.glow, 0.5f + 0.5f * (float) Math.sin(time * 2.2f - i * 0.55f));
        };
    }

}
