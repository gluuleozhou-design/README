package dev.wraith.gui.page;

import dev.wraith.WraithClient;
import dev.wraith.config.ClientSettings;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.GuiState;
import dev.wraith.gui.HudEditorScreen;
import dev.wraith.gui.setting.SettingRow;
import dev.wraith.gui.setting.SettingsList;
import dev.wraith.gui.widget.Button;
import dev.wraith.gui.widget.Feature;
import dev.wraith.gui.widget.FeatureRow;
import dev.wraith.gui.widget.Scroller;
import dev.wraith.gui.widget.SectionCard;
import dev.wraith.gui.widget.TabBar;
import dev.wraith.hud.HudElement;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.render.Render2D;
import dev.wraith.render.RenderUtils;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.MathUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;

import java.util.ArrayList;
import java.util.List;

/** Client settings, split into tabs. Everything on a tab scrolls as one column. */
public final class SettingsPage implements Page {
    public static final List<String> TABS = List.of("Appearance", "Interface", "HUD", "Animations", "Themes", "Configs", "Keybinds", "Performance", "Combat");
    public static final int CONFIGS = 5;
    private static final String[] SUBTITLES = {
            "Colour, glow and surfaces", "Scale, backdrop and sound", "Elements, layout and the editor",
            "Speed and feel of every transition", "Pick a palette", "Save and switch setups",
            "Every module's key in one place", "Particles and effects", "How the server's combat works"};

    private static int lastTab;

    private final TabBar tabs;
    private final Scroller scroller = new Scroller();
    private final List<List<Block>> content = new ArrayList<>();
    private final Screen owner;
    private long shownAt = System.currentTimeMillis();
    private float vx, vy, vw, vh;

    public SettingsPage(Screen owner) {
        this.owner = owner;
        this.tabs = new TabBar(TABS, lastTab, i -> {
            lastTab = i;
            scroller.reset();
            shownAt = System.currentTimeMillis();
            GuiState.blur();
        });
        ClientSettings s = WraithClient.get().settings();
        for (String tab : TABS) {
            List<Block> blocks = new ArrayList<>();
            switch (tab) {
                case "HUD" -> {
                    blocks.add(new ButtonsBlock(
                            new Button("Open HUD editor", Icon.MOVE, Button.Kind.PRIMARY,
                                    () -> MinecraftClient.getInstance().setScreen(new HudEditorScreen(owner))),
                            new Button("Reset positions", Icon.RESET, Button.Kind.SECONDARY,
                                    () -> {
                                        WraithClient.get().hud().resetPositions();
                                        WraithClient.get().notifications().info("HUD reset", "Every element is back in its default spot");
                                    })));
                    for (ClientSettings.Group g : s.groups(tab)) blocks.add(new CardBlock(new SectionCard(g.title(), new SettingsList(g.settings()))));
                    blocks.add(new LabelBlock("Elements"));
                    for (HudElement e : WraithClient.get().hud().getElements()) blocks.add(new RowBlock(new FeatureRow(Feature.of(e))));
                }
                case "Animations" -> {
                    for (ClientSettings.Group g : s.groups(tab)) blocks.add(new CardBlock(new SectionCard(g.title(), new SettingsList(g.settings()))));
                    blocks.add(new LabelBlock("Easing curves"));
                    blocks.add(new EasingPreview());
                }
                case "Themes" -> blocks.add(new ThemeGrid());
                case "Configs" -> blocks.add(new ConfigsBlock());
                case "Keybinds" -> {
                    for (Category c : Category.values()) {
                        List<Module> mods = WraithClient.get().modules().getModules(c);
                        if (mods.isEmpty()) continue;
                        SettingsList list = new SettingsList(List.of());
                        for (Module m : mods) list.add(SettingRow.create(m.keybind).withLabel(m.getName()));
                        blocks.add(new CardBlock(new SectionCard(c.title, list)));
                    }
                }
                default -> {
                    for (ClientSettings.Group g : s.groups(tab)) blocks.add(new CardBlock(new SectionCard(g.title(), new SettingsList(g.settings()))));
                }
            }
            content.add(blocks);
        }
    }

    public void selectTab(int i) { tabs.select(i); }

    public int selectedTab() { return tabs.getSelected(); }

    @Override
    public String title() { return "Settings"; }

    @Override
    public String subtitle() { return SUBTITLES[tabs.getSelected()]; }

    @Override
    public void onShow() { shownAt = System.currentTimeMillis(); }

    @Override
    public void render(DrawContext ctx, float x, float y, float w, float h, float mx, float my, float dt) {
        Theme t = Ui.theme();
        tabs.setBounds(x, y, w - 6f, 20f);
        tabs.render(ctx, mx, my, dt);
        float top = y + 28f;
        float ch = h - 28f;
        vx = x; vy = top; vw = w; vh = ch;

        List<Block> blocks = content.get(tabs.getSelected());
        float[] hs = new float[blocks.size()];
        float total = 0f;
        for (int i = 0; i < blocks.size(); i++) {
            hs[i] = blocks.get(i).measure(w - 6f, dt);
            total += hs[i] + 8f;
        }
        scroller.setBounds(total + 4f, ch);
        float off = scroller.update(dt);
        boolean inside = MathUtil.inside(mx, my, x, top, w, ch);
        float emx = inside ? mx : -1e6f, emy = inside ? my : -1e6f;
        float appear = MathUtil.clamp01((System.currentTimeMillis() - shownAt) / 220f * dev.wraith.animation.Animations.speed());
        appear = 1f - (1f - appear) * (1f - appear);

        RenderUtils.pushScissor(ctx, x - 12f, top, w + 24f, ch);
        Render2D.pushAlpha(appear);
        float cy = top - off + (1f - appear) * 6f;
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            b.setBounds(x, cy, w - 6f, hs[i]);
            if (cy + hs[i] >= top - 2f && cy <= top + ch + 2f) b.render(ctx, emx, emy, dt);
            cy += hs[i] + 8f;
        }
        Render2D.popAlpha();
        RenderUtils.popScissor(ctx);
        scroller.renderBar(ctx, t, x + w - 2.5f, top + 2f, ch - 4f, inside, dt);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (tabs.mouseClicked(mx, my, button)) return true;
        if (!MathUtil.inside(mx, my, vx, vy, vw + 4f, vh)) return false;
        if (scroller.mouseClicked(mx, my)) {
            GuiState.dragging = new ScrollDrag(scroller);
            return true;
        }
        for (Block b : content.get(tabs.getSelected())) if (b.mouseClicked(mx, my, button)) return true;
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
        for (Block b : content.get(tabs.getSelected())) if (b.keyPressed(key, scancode, modifiers)) return true;
        return false;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        for (Block b : content.get(tabs.getSelected())) if (b.charTyped(c, modifiers)) return true;
        return false;
    }

    // --------------------------------------------------------------------- simple blocks

    private static final class CardBlock extends Block {
        private final SectionCard card;

        CardBlock(SectionCard card) { this.card = card; }

        @Override
        float measure(float width, float dt) { return card.measure(dt); }

        @Override
        public void render(DrawContext ctx, float mx, float my, float dt) {
            card.setBounds(x, y, w, h);
            card.render(ctx, mx, my, dt);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) { return card.mouseClicked(mx, my, button); }

        @Override
        public boolean keyPressed(int key, int scancode, int modifiers) { return card.keyPressed(key, scancode, modifiers); }
    }

    private static final class RowBlock extends Block {
        private final FeatureRow row;

        RowBlock(FeatureRow row) { this.row = row; }

        @Override
        float measure(float width, float dt) { return row.measure(dt); }

        @Override
        public void render(DrawContext ctx, float mx, float my, float dt) {
            row.setBounds(x, y, w, h);
            row.render(ctx, mx, my, dt);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) { return row.mouseClicked(mx, my, button); }

        @Override
        public boolean keyPressed(int key, int scancode, int modifiers) { return row.keyPressed(key, scancode, modifiers); }
    }

    private static final class LabelBlock extends Block {
        private final String text;

        LabelBlock(String text) { this.text = text; }

        @Override
        float measure(float width, float dt) { return 10f; }

        @Override
        public void render(DrawContext ctx, float mx, float my, float dt) {
            Theme t = Ui.theme();
            FontRenderer.drawV(ctx, text, x + 2f, y + 6f, t.textMuted, FontStyle.SMALL);
        }
    }

    private static final class ButtonsBlock extends Block {
        private final Button[] buttons;

        ButtonsBlock(Button... buttons) { this.buttons = buttons; }

        @Override
        float measure(float width, float dt) { return 22f; }

        @Override
        public void render(DrawContext ctx, float mx, float my, float dt) {
            float bx = x;
            for (Button b : buttons) {
                float bw = b.preferredWidth() + 6f;
                b.setBounds(bx, y, bw, 22f);
                b.render(ctx, mx, my, dt);
                bx += bw + 6f;
            }
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            for (Button b : buttons) if (b.mouseClicked(mx, my, button)) return true;
            return false;
        }
    }
}
