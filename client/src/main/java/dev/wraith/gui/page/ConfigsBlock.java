package dev.wraith.gui.page;

import dev.wraith.WraithClient;
import dev.wraith.animation.Smooth;
import dev.wraith.config.ConfigManager;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.gui.UiSounds;
import dev.wraith.gui.widget.Button;
import dev.wraith.gui.widget.TextField;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Create, load, save, rename and delete named configs. */
final class ConfigsBlock extends Block {
    private static final float ROW = 30f, TOP = 52f;
    private final TextField name = new TextField("New config name", Icon.PLUS, 24);
    private final Button create = new Button("Create", Icon.PLUS, Button.Kind.PRIMARY, this::createConfig);
    private final Button folder = new Button("Open folder", Icon.FOLDER, Button.Kind.SECONDARY,
            () -> WraithClient.get().config().openFolder());
    private final Button presets = new Button("Create game-mode presets", Icon.SPARK, Button.Kind.SECONDARY, () -> {
        WraithClient.get().config().createPresets();
        refresh(true);
    });
    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Entry> byName = new HashMap<>();
    private long lastRefresh;

    private final class Entry {
        final String config;
        final Smooth hover = new Smooth(0f, 16f);
        final dev.wraith.gui.UiSounds.Hover hoverTick = new dev.wraith.gui.UiSounds.Hover();
        final Button load, save, rename, delete;
        final dev.wraith.gui.widget.BindChip bind;
        TextField renameField;
        long confirmUntil;

        Entry(String config) {
            this.config = config;
            load = new Button("Load", null, Button.Kind.SECONDARY, () -> WraithClient.get().config().load(config));
            save = new Button("Save", Icon.SAVE, Button.Kind.SECONDARY, () -> {
                if (WraithClient.get().config().saveAs(config)) WraithClient.get().notifications().success("Config saved", config);
            });
            rename = new Button("", Icon.PENCIL, Button.Kind.GHOST, this::startRename);
            delete = new Button("", Icon.TRASH, Button.Kind.GHOST, this::delete);
            bind = new dev.wraith.gui.widget.BindChip(() -> WraithClient.get().config().bindOf(config),
                    kb -> WraithClient.get().config().setBind(config, kb));
        }

        void startRename() {
            renameField = new TextField("New name", Icon.PENCIL, 24)
                    .filter(c -> ConfigManager.sanitize(String.valueOf(c)).length() == 1 || c == ' ')
                    .onSubmit(s -> {
                        if (!s.isBlank()) WraithClient.get().config().rename(config, s);
                        renameField = null;
                        GuiState.blur();
                        refresh(true);
                    });
            renameField.setText(config);
            renameField.focus();
        }

        void delete() {
            long now = System.currentTimeMillis();
            if (now < confirmUntil) {
                WraithClient.get().config().delete(config);
                refresh(true);
            } else {
                confirmUntil = now + 2500;
            }
        }
    }

    ConfigsBlock() {
        name.filter(c -> ConfigManager.sanitize(String.valueOf(c)).length() == 1 || c == ' ').onSubmit(s -> createConfig());
        refresh(true);
    }

    private void createConfig() {
        String n = name.getText();
        ConfigManager cm = WraithClient.get().config();
        if (ConfigManager.sanitize(n).isEmpty()) {
            name.focus();
            return;
        }
        if (cm.exists(n)) {
            WraithClient.get().notifications().warn("Name taken", "A config called " + ConfigManager.sanitize(n) + " already exists");
            return;
        }
        if (cm.create(n)) {
            name.setText("");
            GuiState.blur();
            refresh(true);
        }
    }

    private void refresh(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastRefresh < 1500) return;
        lastRefresh = now;
        List<String> names = WraithClient.get().config().list();
        entries.clear();
        Map<String, Entry> old = new HashMap<>(byName);
        byName.clear();
        for (String n : names) {
            Entry e = old.containsKey(n) ? old.get(n) : new Entry(n);
            entries.add(e);
            byName.put(n, e);
        }
    }

    @Override
    float measure(float width, float dt) {
        refresh(false);
        return TOP + 8f + entries.size() * (ROW + 4f);
    }

    @Override
    public void render(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float bw = create.preferredWidth(), fw = folder.preferredWidth();
        name.setBounds(x, y, w - bw - fw - 12f, 20f);
        create.setBounds(x + w - bw - fw - 6f, y, bw, 20f);
        folder.setBounds(x + w - fw, y, fw, 20f);
        name.render(ctx, mx, my, dt);
        create.render(ctx, mx, my, dt);
        folder.render(ctx, mx, my, dt);
        float pw = presets.preferredWidth();
        presets.setBounds(x, y + 26f, pw, 18f);
        presets.render(ctx, mx, my, dt);
        FontRenderer.drawV(ctx, "Hotkeys switch configs in game; press again to switch back", x + pw + 8f, y + 35f, t.textMuted, FontStyle.SMALL);

        String active = WraithClient.get().config().active();
        float r = Ui.r(Ui.R_CARD);
        float ry = y + TOP + 8f;
        for (Entry e : entries) {
            boolean isActive = e.config.equals(active);
            boolean hv = mx >= x && mx < x + w && my >= ry && my < ry + ROW;
            e.hoverTick.update(hv);
            float ho = e.hover.update(hv ? 1f : 0f, dt);
            float fy = ry;
            Render2D.batch(ctx, () -> {
                if (isActive) GlowRenderer.glow(ctx, x, fy, w, ROW, r, 6f, ColorUtil.withAlpha(t.accent, 0.12f));
                Render2D.round(ctx, x, fy, w, ROW, r, ColorUtil.withAlpha(ColorUtil.lerp(t.surface, t.raised, 0.3f + 0.4f * ho), 0.9f));
                Render2D.outline(ctx, x, fy, w, ROW, r, 1f, ColorUtil.withAlpha(t.accent, isActive ? 0.4f : 0.12f + 0.14f * ho));
            });
            float cy = ry + ROW / 2f;
            IconRenderer.draw(ctx, Icon.SAVE, x + 10f, cy - 5f, 10f, isActive ? t.accent : t.textMuted);
            float right = x + w - 8f;
            float btnH = 16f;
            e.delete.setBounds(right - 18f, cy - btnH / 2f, 18f, btnH);
            boolean confirming = System.currentTimeMillis() < e.confirmUntil;
            e.delete.setKind(confirming ? Button.Kind.DANGER : Button.Kind.GHOST);
            e.delete.label(() -> System.currentTimeMillis() < e.confirmUntil ? "Delete?" : "");
            if (confirming) e.delete.setBounds(right - 52f, cy - btnH / 2f, 52f, btnH);
            right = e.delete.x - 3f;
            e.rename.setBounds(right - 18f, cy - btnH / 2f, 18f, btnH);
            right -= 21f;
            float sw = e.save.preferredWidth();
            e.save.setBounds(right - sw, cy - btnH / 2f, sw, btnH);
            right -= sw + 4f;
            float lw = e.load.preferredWidth();
            e.load.setBounds(right - lw, cy - btnH / 2f, lw, btnH);
            e.load.setEnabled(!isActive);
            right -= lw + 6f;
            float kw = e.bind.preferredWidth();
            e.bind.setBounds(right - kw, cy - btnH / 2f, kw, btnH);
            right -= kw + 8f;

            if (e.renameField != null) {
                e.renameField.setBounds(x + 26f, cy - 8f, Math.min(160f, right - x - 30f), 16f);
                e.renameField.render(ctx, mx, my, dt);
                if (!e.renameField.isFocused()) e.renameField = null;
            } else {
                float nx = x + 27f;
                nx += FontRenderer.drawV(ctx, e.config, nx, cy, isActive ? t.text : t.textSecondary, FontStyle.BODY) + 6f;
                if (isActive) {
                    float badgeW = FontRenderer.width("Active", FontStyle.SMALL) + 10f;
                    float bx = nx;
                    Render2D.batch(ctx, () -> Render2D.round(ctx, bx, cy - 5.5f, badgeW, 11f, 5.5f, ColorUtil.withAlpha(t.accent, 0.16f)));
                    FontRenderer.drawCentered(ctx, "Active", bx + badgeW / 2f, cy, t.accent, FontStyle.SMALL);
                }
            }
            e.load.render(ctx, mx, my, dt);
            e.save.render(ctx, mx, my, dt);
            e.rename.render(ctx, mx, my, dt);
            e.delete.render(ctx, mx, my, dt);
            e.bind.render(ctx, mx, my, dt);
            if (e.bind.hovered(mx, my)) GuiState.tooltip = "Hotkey for this config";
            if (e.rename.hovered(mx, my)) GuiState.tooltip = "Rename";
            if (e.delete.hovered(mx, my) && !confirming) GuiState.tooltip = "Delete (click twice)";
            ry += ROW + 4f;
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (name.mouseClicked(mx, my, button)) return true;
        if (create.mouseClicked(mx, my, button) || folder.mouseClicked(mx, my, button) || presets.mouseClicked(mx, my, button)) return true;
        for (Entry e : new ArrayList<>(entries)) {
            if (e.renameField != null && e.renameField.mouseClicked(mx, my, button)) return true;
            if (e.bind.mouseClicked(mx, my, button)) return true;
            if (e.delete.mouseClicked(mx, my, button) || e.rename.mouseClicked(mx, my, button)
                    || e.save.mouseClicked(mx, my, button) || e.load.mouseClicked(mx, my, button)) {
                refresh(true);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scancode, int modifiers) {
        if (name.keyPressed(key, scancode, modifiers)) return true;
        for (Entry e : entries) if (e.renameField != null && e.renameField.keyPressed(key, scancode, modifiers)) return true;
        return false;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (name.charTyped(c, modifiers)) return true;
        for (Entry e : entries) if (e.renameField != null && e.renameField.charTyped(c, modifiers)) return true;
        return false;
    }
}
