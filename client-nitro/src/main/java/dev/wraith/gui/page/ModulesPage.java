package dev.wraith.gui.page;

import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.widget.Feature;
import dev.wraith.gui.widget.FeatureRow;
import dev.wraith.gui.widget.Scroller;
import dev.wraith.module.Module;
import dev.wraith.render.Render2D;
import dev.wraith.render.RenderUtils;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.MathUtil;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** A scrolling column of module rows: one category, or search results. */
public final class ModulesPage implements Page {
    private static final float GAP = 5f;
    private static final Map<Module, FeatureRow> ROWS = new IdentityHashMap<>();

    private final Supplier<String> title;
    private final Supplier<String> subtitle;
    private List<Module> modules = List.of();
    private final List<FeatureRow> visible = new ArrayList<>();
    private final Scroller scroller = new Scroller();
    private long shownAt = System.currentTimeMillis();
    private String emptyText = "Nothing here yet";
    private float vx, vy, vw, vh;

    public ModulesPage(Supplier<String> title, Supplier<String> subtitle) {
        this.title = title;
        this.subtitle = subtitle;
    }

    public void setModules(List<Module> list, boolean restartAnimation) {
        modules = list;
        visible.clear();
        for (Module m : list) visible.add(ROWS.computeIfAbsent(m, k -> new FeatureRow(Feature.of(k))));
        if (restartAnimation) {
            shownAt = System.currentTimeMillis();
            scroller.reset();
        }
    }

    public void setEmptyText(String s) { emptyText = s; }

    public List<Module> modules() { return modules; }

    @Override
    public String title() { return title.get(); }

    @Override
    public String subtitle() { return subtitle.get(); }

    @Override
    public void onShow() { shownAt = System.currentTimeMillis(); }

    private boolean stagger() {
        var s = dev.wraith.WraithClient.settingsOrNull();
        return s == null || s.staggerCards.get();
    }

    @Override
    public void render(DrawContext ctx, float x, float y, float w, float h, float mx, float my, float dt) {
        vx = x; vy = y; vw = w; vh = h;
        Theme t = Ui.theme();
        if (visible.isEmpty()) {
            float cy = y + h * 0.4f;
            float bob = (float) Math.sin(System.currentTimeMillis() / 600.0) * 1.5f;
            dev.wraith.render.LotusRenderer.pod(ctx, x + w / 2f, cy - 8f + bob, 19f, t, System.currentTimeMillis() / 1000f, 0.75f);
            FontRenderer.drawCentered(ctx, emptyText, x + w / 2f, cy + 8f, t.textSecondary, FontStyle.BODY);
            return;
        }
        float content = 0f;
        float[] heights = new float[visible.size()];
        for (int i = 0; i < visible.size(); i++) {
            heights[i] = visible.get(i).measure(dt);
            content += heights[i] + GAP;
        }
        content = Math.max(0f, content - GAP) + 6f;
        scroller.setBounds(content, h);
        float off = scroller.update(dt);
        boolean inside = MathUtil.inside(mx, my, x, y, w, h);
        float emx = inside ? mx : -1e6f, emy = inside ? my : -1e6f;

        RenderUtils.pushScissor(ctx, x - 12f, y, w + 24f, h);
        float cy = y - off;
        float elapsed = (System.currentTimeMillis() - shownAt) / Math.max(1f, 1000f / dev.wraith.animation.Animations.speed());
        for (int i = 0; i < visible.size(); i++) {
            FeatureRow row = visible.get(i);
            float rh = heights[i];
            float appear = stagger() ? MathUtil.clamp01((elapsed - i * 0.028f) / 0.22f) : 1f;
            appear = 1f - (1f - appear) * (1f - appear) * (1f - appear);
            float oy = (1f - appear) * 8f;
            row.setBounds(x, cy + oy, w - 6f, rh);
            if (cy + rh >= y - 2f && cy <= y + h + 2f && appear > 0.01f) {
                Render2D.pushAlpha(appear);
                row.render(ctx, emx, emy, dt);
                Render2D.popAlpha();
            }
            cy += rh + GAP;
        }
        RenderUtils.popScissor(ctx);
        scroller.renderBar(ctx, t, x + w - 2.5f, y + 2f, h - 4f, inside, dt);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!MathUtil.inside(mx, my, vx, vy, vw + 4f, vh)) return false;
        if (scroller.mouseClicked(mx, my)) {
            dev.wraith.gui.GuiState.dragging = new ScrollDrag(scroller);
            return true;
        }
        for (FeatureRow r : visible) if (r.mouseClicked(mx, my, button)) return true;
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double amount) {
        if (!MathUtil.inside(mx, my, vx, vy, vw + 4f, vh)) return false;
        scroller.scroll(amount);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scancode, int modifiers) {
        for (FeatureRow r : visible) if (r.keyPressed(key, scancode, modifiers)) return true;
        return false;
    }
}
