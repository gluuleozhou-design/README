package dev.wraith.hud.elements;

import dev.wraith.WraithClient;
import dev.wraith.bases.BaseMath;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.hud.HudElement;
import dev.wraith.module.impl.render.BaseFinder;
import dev.wraith.render.Icon;
import dev.wraith.render.Render2D;
import dev.wraith.setting.NumberSetting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Base Finder's list: the nearest finds, each with what it is, how sure, how likely untouched,
 * how far and which way, and its coordinates. Shown while Base Finder is on and has found something.
 */
public final class BasesElement extends HudElement {
    private static final float ROW = 11f, PAD = 5f;
    public final NumberSetting rows = add(new NumberSetting("Rows", "How many finds to list", 5, 1, 12, 1));

    public BasesElement() {
        super("bases", "Base Finder", "The nearest bases, stashes and regears Base Finder has found", Icon.HOUSE, true, AnchorX.LEFT, AnchorY.CENTER, 4f, 40f);
    }

    private static BaseFinder module() {
        WraithClient w = WraithClient.get();
        return w == null || w.modules() == null ? null : w.modules().get(BaseFinder.class);
    }

    private record Row(String text, String sub, int color) {}

    private List<Row> rows(boolean editor) {
        List<Row> out = new ArrayList<>();
        BaseFinder m = module();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (m != null && m.isEnabled() && mc.player != null) {
            for (BaseMath.Spot s : m.finds()) {
                if (out.size() >= rows.getInt()) break;
                double dx = s.centerX + 0.5 - mc.player.getX(), dz = s.centerZ + 0.5 - mc.player.getZ();
                int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
                String dir = compass(dx, dz);
                String t = BaseFinder.title(s) + "  " + dist + " m " + dir;
                List<String> why = BaseFinder.details(s);
                String sub = s.centerX + " " + s.centerY + " " + s.centerZ + (why.isEmpty() ? "" : "  " + why.get(0));
                out.add(new Row(t, sub, m.colour(s.verdict.type)));
            }
        }
        if (out.isEmpty() && editor) {
            out.add(new Row("Stash · 97% · ungriefed 81%  412 m NE", "1203 -54 -880  6 shulker boxes, 12 double chests", 0xFFFFC94A));
            out.add(new Row("Spawner base · 96% · ungriefed 77%  95 m S", "88 -40 310  3 placed spawners", 0xFFFF5A5A));
        }
        return out;
    }

    private static String compass(double dx, double dz) {
        double a = Math.toDegrees(Math.atan2(dx, -dz));
        String[] n = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return n[(int) Math.floorMod(Math.round(a / 45.0), 8)];
    }

    @Override
    public boolean isVisible() {
        BaseFinder m = module();
        return super.isVisible() && m != null && m.isEnabled() && !m.finds().isEmpty();
    }

    @Override
    public void measure(boolean editor) {
        float w = 80f;
        List<Row> rs = rows(editor);
        for (Row r : rs) {
            w = Math.max(w, FontRenderer.width(r.text(), FontStyle.LABEL));
            w = Math.max(w, FontRenderer.width(r.sub(), FontStyle.SMALL));
        }
        width = PAD * 2 + 6f + w;
        height = PAD * 2 + Math.max(1, rs.size()) * ROW * 2 - 2f;
    }

    @Override
    public void render(DrawContext ctx, Theme t, float dt, boolean editor) {
        List<Row> rs = rows(editor);
        if (rs.isEmpty()) return;
        float r = Ui.r(4.5f);
        Render2D.batch(ctx, () -> {
            Render2D.shadow(ctx, 0, 0, width, height, r, 6f, ColorUtil.withAlpha(0xFF000000, 0.22f));
            Render2D.roundGradient(ctx, 0, 0, width, height, r, ColorUtil.withAlpha(t.raised, 0.78f), ColorUtil.withAlpha(t.background, 0.82f), true);
            Render2D.outline(ctx, 0, 0, width, height, r, 1f, ColorUtil.withAlpha(t.text, 0.09f), ColorUtil.withAlpha(t.text, 0.03f), true);
            for (int i = 0; i < rs.size(); i++) {
                float y = PAD + i * ROW * 2;
                Render2D.rect(ctx, PAD, y + 1.5f, 2f, ROW * 2 - 5f, rs.get(i).color());
            }
        });
        for (int i = 0; i < rs.size(); i++) {
            float y = PAD + i * ROW * 2;
            FontRenderer.drawV(ctx, rs.get(i).text(), PAD + 6f, y + ROW / 2f, t.text, FontStyle.LABEL);
            FontRenderer.drawV(ctx, rs.get(i).sub(), PAD + 6f, y + ROW * 1.5f - 1f, ColorUtil.withAlpha(t.text, 0.6f), FontStyle.SMALL);
        }
    }
}
