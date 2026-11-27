package dev.wraith.gui.setting;

import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.UiSounds;
import dev.wraith.gui.widget.TextField;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.setting.BlockListSetting;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.block.Block;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pick any blocks: type part of a name ("diamond", "spawner", "ancient") and click a
 * suggestion to add it; click the cross on a chip to remove it.
 */
public final class BlockListRow extends SettingRow {
    private static final float HEAD = 18f, FIELD = 16f, SUGGEST = 13f, CHIP = 14f, GAP = 4f;
    private static List<String[]> catalogue; // {id, display name, lower-case search text}

    private final BlockListSetting s;
    private final TextField field;
    private List<String[]> matches = List.of();
    private float chipsH;

    BlockListRow(BlockListSetting s) {
        super(s);
        this.s = s;
        this.field = new TextField("Add a block: diamond, spawner, chest...", Icon.SEARCH, 40)
                .onChange(this::search)
                .onSubmit(q -> {
                    if (!matches.isEmpty()) add(matches.get(0)[0]);
                });
    }

    private static List<String[]> catalogue() {
        if (catalogue == null) {
            List<String[]> out = new ArrayList<>();
            for (Identifier id : Registries.BLOCK.getIds()) {
                Block b = Registries.BLOCK.get(id);
                String name = b.getName().getString();
                out.add(new String[]{id.toString(), name, (name + " " + id.getPath().replace('_', ' ')).toLowerCase(Locale.ROOT)});
            }
            out.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
            catalogue = out;
        }
        return catalogue;
    }

    private void search(String q) {
        String needle = q.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            matches = List.of();
            return;
        }
        List<String[]> starts = new ArrayList<>(), contains = new ArrayList<>();
        for (String[] e : catalogue()) {
            if (s.contains(e[0])) continue;
            if (e[1].toLowerCase(Locale.ROOT).startsWith(needle)) starts.add(e);
            else if (e[2].contains(needle)) contains.add(e);
            if (starts.size() >= 5) break;
        }
        starts.addAll(contains);
        matches = starts.size() > 5 ? starts.subList(0, 5) : starts;
    }

    private void add(String id) {
        s.add(id);
        UiSounds.toggle(true);
        field.setText("");
    }

    private static String nameOf(String id) {
        for (String[] e : catalogue()) if (e[0].equals(id)) return e[1];
        return id;
    }

    @Override
    public float fullHeight() { return HEAD + FIELD + GAP + matches.size() * SUGGEST + (matches.isEmpty() ? 0 : GAP) + chipsH; }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float saveH = h;
        h = HEAD;
        drawLabel(ctx, t, mx, my, y + HEAD / 2f, dt);
        h = saveH;
        int n = s.get().size();
        FontRenderer.drawRight(ctx, n == 0 ? "None" : n + (n == 1 ? " block" : " blocks"), x + w, y + HEAD / 2f, t.textMuted, FontStyle.SMALL);

        float cy = y + HEAD;
        field.setBounds(x, cy, w, FIELD);
        field.render(ctx, mx, my, dt);
        cy += FIELD + GAP;

        for (String[] m : matches) {
            boolean hv = mx >= x && mx < x + w && my >= cy && my < cy + SUGGEST;
            if (hv) Render2D.round(ctx, x, cy, w, SUGGEST, Ui.r(Ui.R_CHIP), ColorUtil.withAlpha(t.accent, 0.14f));
            IconRenderer.draw(ctx, Icon.PLUS, x + 4f, cy + 3.5f, 6f, hv ? t.accent : t.textMuted, 0f);
            FontRenderer.drawV(ctx, m[1], x + 14f, cy + SUGGEST / 2f, hv ? t.text : t.textSecondary, FontStyle.SMALL);
            FontRenderer.drawRight(ctx, m[0].replace("minecraft:", ""), x + w - 3f, cy + SUGGEST / 2f, t.textMuted, FontStyle.SMALL);
            cy += SUGGEST;
        }
        if (!matches.isEmpty()) cy += GAP;

        // chips, wrapping onto new lines
        float cx = x, rowTop = cy;
        for (String id : s.get()) {
            String label = nameOf(id);
            float cw = FontRenderer.width(label, FontStyle.SMALL) + 20f;
            if (cx + cw > x + w && cx > x) {
                cx = x;
                cy += CHIP + 3f;
            }
            boolean hv = mx >= cx + cw - 12f && mx < cx + cw && my >= cy && my < cy + CHIP;
            Render2D.round(ctx, cx, cy, cw, CHIP, CHIP / 2f, ColorUtil.withAlpha(t.accent, 0.13f));
            Render2D.outline(ctx, cx, cy, cw, CHIP, CHIP / 2f, 1f, ColorUtil.withAlpha(t.accent, 0.35f));
            FontRenderer.drawV(ctx, label, cx + 6f, cy + CHIP / 2f, t.text, FontStyle.SMALL);
            IconRenderer.draw(ctx, Icon.CROSS, cx + cw - 10f, cy + 4f, 6f, hv ? t.accent : t.textMuted, 0f);
            cx += cw + 4f;
        }
        chipsH = s.get().isEmpty() ? 0f : (cy - rowTop) + CHIP + 2f;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return false;
        if (field.mouseClicked(mx, my, button)) return true;
        float cy = y + HEAD + FIELD + GAP;
        for (String[] m : matches) {
            if (mx >= x && mx < x + w && my >= cy && my < cy + SUGGEST) {
                add(m[0]);
                return true;
            }
            cy += SUGGEST;
        }
        if (!matches.isEmpty()) cy += GAP;
        float cx = x;
        for (String id : new ArrayList<>(s.get())) {
            float cw = FontRenderer.width(nameOf(id), FontStyle.SMALL) + 20f;
            if (cx + cw > x + w && cx > x) {
                cx = x;
                cy += CHIP + 3f;
            }
            if (mx >= cx + cw - 12f && mx < cx + cw && my >= cy && my < cy + CHIP) {
                s.remove(id);
                UiSounds.toggle(false);
                return true;
            }
            cx += cw + 4f;
        }
        return false;
    }
}
