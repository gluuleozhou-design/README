package dev.wraith.gui;

import dev.wraith.WraithClient;
import dev.wraith.animation.Animation;
import dev.wraith.animation.Ease;
import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.page.ModulesPage;
import dev.wraith.gui.page.Page;
import dev.wraith.gui.page.SettingsPage;
import dev.wraith.gui.widget.TextField;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.module.impl.client.ClickGuiModule;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Icon;
import dev.wraith.render.IconRenderer;
import dev.wraith.render.LotusRenderer;
import dev.wraith.render.Sheen;
import dev.wraith.render.ParticleSystem;
import dev.wraith.render.Render2D;
import dev.wraith.render.RenderUtils;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import dev.wraith.util.MathUtil;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * The main menu: a sidebar of categories and pages on the left, a column of module rows on
 * the right. Right Shift (the ClickGUI keybind) opens and closes it. Each time it opens, the
 * lotus above the wordmark blooms from a pod and a sweep of light crosses the window.
 */
public final class ClickGui extends WraithScreen {
    private static final float SIDEBAR = 150f, ITEM_H = 23f, HEADER = 48f;
    /** Sidebar header: where the lotus's petals meet, the wordmark's centre line, the first nav row. */
    private static final float LOTUS_BASE = 34f, LOTUS_SCALE = 21f, WORD_Y = 27f, NAV_TOP = 66f;
    /**
     * The opening: the lotus blooms on its own (twice the speed of {@link LotusRenderer}'s clock),
     * fades out and the wordmark takes its place. Seconds after opening, at animation speed 1.
     */
    private static final float BLOOM_SPEED = 2f, FLOWER_FADE = 0.92f, FLOWER_FADE_TIME = 0.3f, WORD_IN = 1.0f, WORD_IN_TIME = 0.32f;
    /** The wordmark is drawn this much bigger than the script face's size (sharp: baked at the bigger size). */
    private static final float WORD_SCALE = 1.4f;
    /** When the shine starts after opening, and how long it takes to cross, in seconds. */
    private static final float SHINE_DELAY = 0.05f, SHINE_TIME = 0.42f;
    /**
     * The model intro (seconds): the model's lotus blooms big in the middle of the screen at
     * {@link #INTRO_SPEED} times the lotus clock with its own effects, collapses into a point at
     * {@link #INTRO_IMPLODE}, and at {@link #INTRO_DET} explodes in the model's way; the menu pops out
     * of the blast in {@link #INTRO_POP}. (Before v1.8 the flower flew into the
     * sidebar header while the window fades in, holds there a moment and gives way to the wordmark.
     */
    private static final float INTRO_SPEED = 2.5f, INTRO_IMPLODE = 0.5f, INTRO_DET = 0.64f, INTRO_POP = 0.24f,
            INTRO_END = INTRO_DET + 1.4f, INTRO_WORD = INTRO_DET + 0.16f;
    private boolean blastPlayed;
    private static boolean introPlayed;
    private boolean introOn;

    private enum View { CATEGORY, SETTINGS, LIST }

    /** The two quick lists at the top of the sidebar. */
    private enum ListKind { FAVORITES, ACTIVE }

    private ListKind listKind = ListKind.FAVORITES;
    private static ListKind lastList = ListKind.FAVORITES;

    private static Category lastCategory = Category.COMBAT;
    private static Section lastSection;
    private static boolean combatExpanded = true;
    private static View lastView = View.CATEGORY;

    private final List<NavItem> nav = new ArrayList<>();
    private final ModulesPage modulesPage;
    private SettingsPage settingsPage;
    private final TextField search;
    private final dev.wraith.render.ThemeAmbience ambience = new dev.wraith.render.ThemeAmbience();
    private final ParticleSystem sparks = new ParticleSystem();
    private final Smooth pillY = new Smooth(-1f, 15f);
    private final Smooth pillH = new Smooth(-1f, 15f);
    private final Smooth expand = new Smooth(1f, 14f);
    private Section section;
    private final Animation pageAnim = new Animation(1f, 260f, Ease.OUT_CUBIC);

    private Category category;
    private View view;
    private Page page;
    private float time;
    /** Seconds since the menu opened, at animation speed (drives the bloom and the shine). */
    private float openT;
    private int initW = -1, initH = -1;
    private boolean soundedOpen;
    private final UiSounds.HoverIndex navHoverTick = new UiSounds.HoverIndex();
    private String lastQuery = "";

    // layout (interface units)
    private float wx, wy, ww, wh;

    private final class NavItem {
        final String label;
        final Icon icon;
        final Category category;
        final Section sectionOf;
        final Runnable action;
        ListKind list;
        final Smooth hover = new Smooth(0f, 16f);
        float y, h;
        boolean dividerBefore;

        NavItem(String label, Icon icon, Category category, Runnable action) {
            this(label, icon, category, null, action);
        }

        NavItem(String label, Icon icon, Category category, Section sectionOf, Runnable action) {
            this.label = label;
            this.icon = icon;
            this.category = category;
            this.sectionOf = sectionOf;
            this.action = action;
        }

        boolean child() { return sectionOf != null; }

        boolean selected() {
            if (list != null) return view == View.LIST && listKind == list;
            if (sectionOf != null) return view == View.CATEGORY && ClickGui.this.category == Category.COMBAT && section == sectionOf;
            if (category != null) return view == View.CATEGORY && ClickGui.this.category == category && (category != Category.COMBAT || section == null);
            if (label.equals("Configs")) return view == View.SETTINGS && settingsPage != null && settingsPage.selectedTab() == SettingsPage.CONFIGS;
            if (label.equals("Settings")) return view == View.SETTINGS && (settingsPage == null || settingsPage.selectedTab() != SettingsPage.CONFIGS);
            return false;
        }
    }

    public ClickGui() {
        this(null);
    }

    public ClickGui(Screen parent) {
        super(Text.literal("Wraith"), parent);
        modulesPage = new ModulesPage(this::modulesTitle, this::modulesSubtitle);
        search = new TextField("Search modules and settings", Icon.SEARCH, 32).onChange(this::onSearch);
        dev.wraith.model.Models.refresh();
        NavItem fav = new NavItem("Favourites", Icon.STAR, null, () -> showList(ListKind.FAVORITES));
        fav.list = ListKind.FAVORITES;
        nav.add(fav);
        NavItem act = new NavItem("On now", Icon.POWER, null, () -> showList(ListKind.ACTIVE));
        act.list = ListKind.ACTIVE;
        nav.add(act);
        for (Category c : Category.values()) {
            if (c == Category.COMBAT) {
                NavItem combat = new NavItem(c.title, c.icon, c, this::clickCombat);
                combat.dividerBefore = true;
                nav.add(combat);
                for (Section sec : Section.values()) nav.add(new NavItem(sec.title, sec.icon, c, sec, () -> showSection(sec)));
            } else {
                nav.add(new NavItem(c.title, c.icon, c, () -> showCategory(c)));
            }
        }
        expand.set(combatExpanded ? 1f : 0f);
        NavItem hud = new NavItem("HUD editor", Icon.MOVE, null, () -> client.setScreen(new HudEditorScreen(this)));
        hud.dividerBefore = true;
        nav.add(hud);
        nav.add(new NavItem("Model", Icon.LOGO, null, () -> client.setScreen(new ModelScreen(this))));
        nav.add(new NavItem("Configs", Icon.FOLDER, null, () -> showSettings(SettingsPage.CONFIGS)));
        nav.add(new NavItem("Settings", Icon.GEAR, null, () -> showSettings(-1)));

        boolean remember = WraithClient.get().settings().rememberPage.get();
        if (remember && lastView == View.LIST) {
            category = lastCategory;
            showList(lastList);
        } else if (remember && lastView == View.SETTINGS) {
            category = lastCategory;
            showSettings(-2);
        } else {
            if (remember && lastCategory == Category.COMBAT && lastSection != null) showSection(lastSection);
            else showCategory(remember ? lastCategory : Category.COMBAT);
        }
    }

    private static boolean nitroSounded = true;

    @Override
    protected void init() {
        if (!soundedOpen) {
            soundedOpen = true;
            var s = WraithClient.get().settings();
            introOn = !dev.wraith.animation.Animations.reducedMotion() && (s.menuIntro.is("Every open") || (s.menuIntro.is("First open") && !introPlayed));
            if (introOn) {
                introPlayed = true;
                blastPlayed = false;
                UiSounds.introRise(dev.wraith.model.Models.current()); // the charge; the blast plays on the explosion
            } else UiSounds.open();
            nitroSounded = false; // the Nitro tag's stinger plays once per open, as it lights up
        }
        if (initW == width && initH == height) {
            // Coming back from the HUD editor: replay the entrance.
            openAnim.play(0f, 1f);
            openT = 0f;
            introOn = false;
        }
        initW = width;
        initH = height;
    }

    @Override
    protected float minW() { return 480f; }

    @Override
    protected float minH() { return 346f; }

    // ------------------------------------------------------------------ navigation

    private void clickCombat() {
        if (view == View.CATEGORY && category == Category.COMBAT && section == null && !searching()) {
            combatExpanded = !combatExpanded; // second click folds the sections away
            return;
        }
        combatExpanded = true;
        showCategory(Category.COMBAT);
    }

    private void showSection(Section sec) {
        category = Category.COMBAT;
        lastCategory = category;
        section = sec;
        lastSection = sec;
        view = View.CATEGORY;
        lastView = view;
        if (!search.getText().isEmpty()) search.setText("");
        modulesPage.setModules(WraithClient.get().modules().getModules(Category.COMBAT, sec), true);
        modulesPage.setEmptyText("No modules in " + sec.title + " yet");
        switchPage(modulesPage);
    }

    private void showCategory(Category c) {
        category = c;
        section = null;
        lastSection = null;
        lastCategory = c;
        view = View.CATEGORY;
        lastView = view;
        if (!search.getText().isEmpty()) search.setText("");
        modulesPage.setModules(WraithClient.get().modules().getModules(c), true);
        modulesPage.setEmptyText("No modules in " + c.title + " yet");
        switchPage(modulesPage);
    }

    /** Favourites (modules you middle-clicked) or everything that's on right now. */
    private void showList(ListKind kind) {
        listKind = kind;
        lastList = kind;
        view = View.LIST;
        lastView = view;
        if (category == null) category = Category.COMBAT;
        if (!search.getText().isEmpty()) search.setText("");
        modulesPage.setModules(listModules(kind), true);
        modulesPage.setEmptyText(kind == ListKind.FAVORITES ? "Middle-click any module to pin it here" : "Nothing is on right now");
        switchPage(modulesPage);
    }

    private List<Module> listModules(ListKind kind) {
        List<Module> out = new java.util.ArrayList<>();
        var w = WraithClient.get();
        for (Module m : w.modules().getModules()) {
            if (!m.isToggleable()) continue;
            if (kind == ListKind.FAVORITES ? w.config().isFavorite(m.getName()) : m.isEnabled() && m.getCategory() != Category.CLIENT) out.add(m);
        }
        return out;
    }

    /** @param tab tab index, -1 for "the last non-config tab", -2 to keep the remembered tab */
    private void showSettings(int tab) {
        if (settingsPage == null) settingsPage = new SettingsPage(this);
        view = View.SETTINGS;
        lastView = view;
        if (!search.getText().isEmpty()) search.setText("");
        if (tab >= 0) settingsPage.selectTab(tab);
        else if (tab == -1 && settingsPage.selectedTab() == SettingsPage.CONFIGS) settingsPage.selectTab(0);
        switchPage(settingsPage);
    }

    private void switchPage(Page p) {
        if (page != p) {
            page = p;
            pageAnim.play(0f, 1f);
            p.onShow();
        }
    }

    private void onSearch(String q) {
        if (q.isBlank()) {
            lastQuery = "";
            if (view == View.CATEGORY) {
                if (section != null) showSection(section);
                else showCategory(category);
            } else if (view == View.LIST) {
                showList(listKind);
            } else {
                switchPage(settingsPage);
            }
            return;
        }
        boolean fresh = page != modulesPage || lastQuery.isBlank();
        lastQuery = q;
        modulesPage.setModules(WraithClient.get().modules().search(q), fresh);
        modulesPage.setEmptyText("Nothing matches \u201c" + q.trim() + "\u201d");
        switchPage(modulesPage);
    }

    private boolean searching() { return !search.getText().isBlank(); }

    private String modulesTitle() {
        if (searching()) return "Search";
        if (view == View.LIST) return listKind == ListKind.FAVORITES ? "Favourites" : "On now";
        return section != null ? section.title : category.title;
    }

    private String modulesSubtitle() {
        if (searching()) {
            int n = modulesPage.modules().size();
            return n == 1 ? "1 result" : n + " results";
        }
        if (view == View.LIST) {
            return listKind == ListKind.FAVORITES ? "Your pinned modules. Middle-click a module to pin or unpin it"
                    : "Everything you have on, across every tab";
        }
        List<Module> mods = WraithClient.get().modules().getModules(category, section);
        int on = 0, toggleable = 0;
        for (Module m : mods) {
            if (!m.isToggleable()) continue;
            toggleable++;
            if (m.isEnabled()) on++;
        }
        String count = mods.size() == 1 ? "1 module" : mods.size() + " modules";
        String base = toggleable == 0 ? count : count + ", " + on + " enabled";
        return section != null ? "Combat section, " + base : base;
    }

    // ------------------------------------------------------------------ rendering

    private void layout() {
        ww = MathUtil.clamp(uiW * 0.72f, 470f, 780f);
        wh = MathUtil.clamp(uiH * 0.8f, 334f, 500f);
        ww = Math.min(ww, uiW - 10f);
        wh = Math.min(wh, uiH - 10f);
        wx = (uiW - ww) / 2f;
        wy = (uiH - wh) / 2f;
    }

    @Override
    protected void renderContent(DrawContext ctx, float mx, float my, float dt) {
        time += dt;
        openT += dt * dev.wraith.animation.Animations.speed();
        layout();
        Theme t = Ui.theme();
        GuiState.particles = sparks;
        float rw = Ui.r(Ui.R_WINDOW);

        // the model intro: the flower blooms, collapses and explodes; the menu pops out of the blast
        boolean intro = introOn && openT < INTRO_END && !isClosing();
        dev.wraith.model.Model im = dev.wraith.model.Models.current();
        float since = openT - INTRO_DET;
        if (intro && !blastPlayed && since >= 0f) {
            blastPlayed = true;
            UiSounds.blast(im);
        }
        var ms = ctx.getMatrices();
        float[] shake = !intro ? null : since >= 0f ? dev.wraith.render.ModelFx.blastShake(im, since)
                : openT * INTRO_SPEED < dev.wraith.render.Lotus.FLASH ? dev.wraith.render.ModelFx.shake(im, openT * INTRO_SPEED) : null;
        ms.push();
        if (shake != null) ms.translate(shake[0], shake[1], 0f);
        if (intro && since < 0.4f) drawIntroBack(ctx, t, since);
        float winIn = 1f, winScale = 1f;
        if (introOn) {
            float p = MathUtil.clamp01(since / INTRO_POP);
            winIn = MathUtil.clamp01(p * 1.7f);
            winIn = winIn * winIn * (3f - 2f * winIn);
            float c1 = 2.2f, c3 = c1 + 1f, q = p - 1f; // ease out with a small overshoot
            winScale = 0.84f + 0.16f * (1f + c3 * q * q * q + c1 * q * q);
        }
        Render2D.pushAlpha(winIn);
        if (winScale != 1f) { // the window bursts out of the blast
            ms.translate(uiW / 2f, uiH / 2f, 0f);
            ms.scale(winScale, winScale, 1f);
            ms.translate(-uiW / 2f, -uiH / 2f, 0f);
        }

        drawWindow(ctx, t, rw);

        // The themed backdrop (stars and shooting stars in Void, embers, fireflies, snow, or motes),
        // behind the content.
        ambience.tick(dt, wx, wy, ww, wh, t);
        RenderUtils.pushScissor(ctx, wx, wy, ww, wh);
        ambience.render(ctx, wx, wy, ww, wh, t);
        RenderUtils.popScissor(ctx);

        drawSidebar(ctx, t, mx, my, dt, rw);
        drawContent(ctx, t, mx, my, dt);

        sparks.update(dt);
        sparks.render(ctx);

        if (t.gild > 0.01f) Render2D.batch(ctx, () -> dev.wraith.render.Gilding.lining(ctx, wx, wy, ww, wh, rw, time, t.gild));
        // the model's signature now and then (lightning along the edges, a hexagon sweep, a blade glint)
        if (WraithClient.get().settings().modelEffects.get() && !dev.wraith.animation.Animations.reducedMotion()) {
            dev.wraith.model.Model mod = dev.wraith.model.Models.current();
            dev.wraith.render.ModelFx.ambient(ctx, mod, wx, wy, ww, wh, time, dev.wraith.render.LotusGlow.ink(t, mod));
            if (!intro && dev.wraith.render.ModelFx.zapBetween(mod, time - dt, time)) UiSounds.zap(); // each flash buzzes softly
        }
        drawShine(ctx, t, rw);
        Render2D.popAlpha();
        if (intro) drawIntroFront(ctx, t, since);
        ms.pop();
    }

    /** Where the intro's flower blooms (petals meet here) and how big it is, in interface units. */
    private float introK() { return Math.min(uiW, uiH) * 0.24f; }

    /** The intro behind the window: the screen darkens, the model's effects gather, then it clears with the blast. */
    private void drawIntroBack(DrawContext ctx, Theme t, float since) {
        dev.wraith.model.Model m = dev.wraith.model.Models.current();
        float k = introK(), cx = uiW / 2f, cy = uiH / 2f + k * 0.55f;
        float dark = MathUtil.clamp01(openT / 0.12f) * (1f - MathUtil.clamp01(since / 0.35f));
        Render2D.batch(ctx, () -> {
            Render2D.rect(ctx, 0, 0, uiW, uiH, ColorUtil.withAlpha(0xFF020105, 0.6f * dark));
            Render2D.glowDot(ctx, cx, cy - k * 0.5f, k * 0.2f, k * 3.2f, ColorUtil.withAlpha(LotusRenderer.glowColor(t, m), 0.12f * dark));
        });
        if (openT < INTRO_IMPLODE) dev.wraith.render.ModelFx.introBack(ctx, m, cx, cy, k, openT * INTRO_SPEED, dev.wraith.render.LotusGlow.ink(t, m));
    }

    /** Over the window: the flower blooming and collapsing, then the explosion. */
    private void drawIntroFront(DrawContext ctx, Theme t, float since) {
        dev.wraith.model.Model m = dev.wraith.model.Models.current();
        var ink = dev.wraith.render.LotusGlow.ink(t, m);
        float k0 = introK(), cx0 = uiW / 2f, cy0 = uiH / 2f + k0 * 0.55f;
        if (since >= 0f) {
            dev.wraith.render.ModelFx.blast(ctx, m, cx0, cy0, k0, since, uiW, uiH, ink);
            return;
        }
        if (openT < INTRO_IMPLODE) {
            dev.wraith.render.LotusGlow.bloom(ctx, m, cx0, cy0, k0, openT * INTRO_SPEED, ink);
            return;
        }
        float p = MathUtil.clamp01((openT - INTRO_IMPLODE) / (INTRO_DET - INTRO_IMPLODE));
        float shrink = 1f - p * p;
        if (shrink > 0.02f) { // collapsing towards its heart, which sits a little above where the petals meet
            float lift = k0 * 0.4f * (1f - shrink);
            dev.wraith.render.LotusGlow.bloom(ctx, m, cx0, cy0 - lift, k0 * shrink, INTRO_IMPLODE * INTRO_SPEED, ink);
        }
        dev.wraith.render.ModelFx.implode(ctx, m, cx0, cy0, k0, p, ink);
    }

    /** Three quick bars of light from the bottom-right corner to the top left as the menu opens. */
    private void drawShine(DrawContext ctx, Theme t, float r) {
        var s = WraithClient.get().settings();
        if (!s.openShine.get() || dev.wraith.animation.Animations.reducedMotion() || isClosing()) return;
        float p = (openT - (introOn ? INTRO_DET + 0.05f : 0f) - SHINE_DELAY) / SHINE_TIME;
        if (p <= 0f || p >= 1f) return;
        int light = ColorUtil.withAlpha(ColorUtil.lerp(0xFFFFFFFF, t.glow, 0.25f), 0.11f);
        float e = Sheen.ease(p);
        Render2D.batch(ctx, () -> Sheen.draw(Render2D.sink(ctx), wx, wy, ww, wh, r, e, light));
    }

    private void drawWindow(DrawContext ctx, Theme t, float r) {
        float o = dev.wraith.render.BlurRenderer.panelOpacity();
        Render2D.batch(ctx, () -> {
            Render2D.shadow(ctx, wx, wy, ww, wh, r, 26f, ColorUtil.withAlpha(0xFF000000, 0.55f));
            GlowRenderer.glow(ctx, wx, wy, ww, wh, r, 14f, ColorUtil.withAlpha(t.accent, 0.06f));
            // content side
            Render2D.roundGradient(ctx, wx, wy, ww, wh, r, ColorUtil.withAlpha(ColorUtil.lerp(t.background, t.surface, 0.55f), o),
                    ColorUtil.withAlpha(t.background, Math.min(1f, o + 0.03f)), true);
            // sidebar: slightly deeper, with a cold light falling from the top
            Render2D.round(ctx, wx, wy, SIDEBAR, wh, r, 0f, 0f, r,
                    ColorUtil.withAlpha(ColorUtil.lerp(t.background, t.accentDeep, 0.10f), o),
                    ColorUtil.withAlpha(ColorUtil.lerp(t.background, t.accentDeep, 0.04f), o), true);
            dev.wraith.render.Gilding.texture(ctx, wx, wy, ww, wh, r, t.gild); // Gilded Obsidian: obsidian grain and sheen
            Render2D.outline(ctx, wx, wy, ww, wh, r, 1f, ColorUtil.withAlpha(t.accent, 0.28f * (1f - t.gild)), ColorUtil.withAlpha(t.accent, 0.08f * (1f - t.gild)), true);
            // glowing divider between sidebar and content
            float dx = wx + SIDEBAR - 0.5f;
            int mid = ColorUtil.withAlpha(t.accent, 0.55f), clear = ColorUtil.withAlpha(t.accent, 0f);
            Render2D.gradientRect(ctx, dx, wy + 1f, 1f, wh / 2f, clear, clear, mid, mid);
            Render2D.gradientRect(ctx, dx, wy + wh / 2f, 1f, wh / 2f - 1f, mid, mid, clear, clear);
            GlowRenderer.glow(ctx, dx, wy + wh * 0.3f, 1f, wh * 0.4f, 0.5f, 7f, ColorUtil.withAlpha(t.accent, 0.12f));
            if (WraithClient.get().settings().nitroEmbers.get()) drawNitroHeat(ctx, t, r, dx);
        });
    }

    /**
     * Nitro: heat rising off the bottom of the window, embers drifting up behind the content, and
     * a pulse of flame climbing the sidebar's divider now and then. Theme colours throughout.
     */
    private void drawNitroHeat(DrawContext ctx, Theme t, float r, float dx) {
        float time = (System.currentTimeMillis() % 1_000_000L) / 1000f;
        float fade = MathUtil.clamp01(openT / 0.6f) * (isClosing() ? 0.5f : 1f);
        if (fade <= 0.01f) return;
        // the heat: a soft glow standing on the bottom edge, breathing
        float breathe = 0.8f + 0.2f * (float) Math.sin(time * 1.7f);
        int hot = ColorUtil.withAlpha(t.glow, 0.13f * breathe * fade), none = ColorUtil.withAlpha(t.glow, 0f);
        Render2D.gradientRect(ctx, wx + r, wy + wh - 46f, ww - 2f * r, 45f, none, none, hot, hot);
        Render2D.gradientRect(ctx, wx + r * 0.6f, wy + wh - 1.6f, ww - 1.2f * r, 1f,
                ColorUtil.withAlpha(t.glow, 0f), ColorUtil.withAlpha(t.glow, 0f), ColorUtil.withAlpha(t.glow, 0.32f * fade), ColorUtil.withAlpha(t.glow, 0.32f * fade));
        // embers: each one its own lane, speed and sway
        int n = (int) (26 * WraithClient.get().settings().particleDensity.getFloat());
        for (int i = 0; i < n; i++) {
            float seed = i * 0.6180339f;
            float lane = seed - (float) Math.floor(seed);
            float period = 3.2f + (i * 0.37f % 1f) * 3.4f;
            float cyc = ((time + i * 1.913f) / period) % 1f;
            float ex = wx + 10f + lane * (ww - 20f) + (float) Math.sin(time * 1.3f + i) * 6f * cyc;
            float ey = wy + wh - 4f - cyc * wh * (0.35f + (i % 5) * 0.08f);
            float a = (float) Math.sin(Math.PI * cyc) * fade * (0.32f + (i % 3) * 0.1f);
            if (a <= 0.01f) continue;
            int c = ColorUtil.lerp(t.glow, 0xFFFFFFFF, (i % 4) * 0.12f);
            Render2D.glowDot(ctx, ex, ey, 0.55f + (i % 3) * 0.25f, 3.4f, ColorUtil.withAlpha(c, a));
        }
        // the divider pulse: a flame of light climbing it every few seconds
        float cyc = (time / 4.6f) % 1f;
        if (cyc < 0.42f) {
            float k = cyc / 0.42f;
            float py = wy + wh - 6f - k * (wh - 12f);
            float a = (float) Math.sin(Math.PI * k) * fade;
            GlowRenderer.glow(ctx, dx, py - 14f, 1f, 28f, 0.5f, 6f, ColorUtil.withAlpha(t.glow, 0.28f * a));
            Render2D.gradientRect(ctx, dx - 0.25f, py - 18f, 1.5f, 18f, ColorUtil.withAlpha(t.glow, 0f), ColorUtil.withAlpha(t.glow, 0f),
                    ColorUtil.withAlpha(0xFFFFFFFF, 0.55f * a), ColorUtil.withAlpha(0xFFFFFFFF, 0.55f * a));
        }
    }

    private void drawSidebar(DrawContext ctx, Theme t, float mx, float my, float dt, float rw) {
        // the opening: just the lotus blooming where the wordmark goes, then it fades out and
        // the wordmark takes its place
        float cx = wx + SIDEBAR / 2f;
        boolean bloom = WraithClient.get().settings().logoBloom.get() && !dev.wraith.animation.Animations.reducedMotion();
        float wordAt = introOn ? INTRO_WORD : bloom ? WORD_IN : 0f;
        if (bloom && !introOn) {
            float out = MathUtil.clamp01((openT - FLOWER_FADE) / FLOWER_FADE_TIME);
            float alpha = 1f - out * out * (3f - 2f * out);
            if (alpha > 0.004f) {
                float lift = out * out * 5f, grow = 1f + 0.08f * out; // it dissolves upwards as it goes
                RenderUtils.pushScissor(ctx, wx, wy, ww, wh); // the rays and loose petals stay inside the window
                Render2D.pushAlpha(alpha);
                LotusRenderer.opening(ctx, cx, wy + LOTUS_BASE - lift, LOTUS_SCALE * grow, openT * BLOOM_SPEED, t);
                Render2D.popAlpha();
                RenderUtils.popScissor(ctx);
            }
        }

        // wordmark: flowing script (gothic blackletter in Emerald) with a shimmer (one sweep as it appears, then a slow one), and a
        // quiet tagline under it
        float in = MathUtil.clamp01((openT - wordAt) / WORD_IN_TIME);
        float wordA = in * in * (3f - 2f * in);
        if (wordA > 0.004f) {
            float rise = (1f - wordA) * 5f;
            float breathe = 0.75f + 0.25f * (float) Math.sin(time * 1.4f);
            // bigger: drawn scaled about its centre, with the glyphs baked at the bigger size so it stays crisp
            float phys = Render2D.physicalScale();
            var ms = ctx.getMatrices();
            ms.push();
            ms.translate(cx, wy + WORD_Y + rise, 0f);
            ms.scale(WORD_SCALE, WORD_SCALE, 1f);
            Render2D.setPhysicalScale(phys * WORD_SCALE);
            dev.wraith.font.FontManager.setPhysicalScale(phys * WORD_SCALE);
            FontStyle wf = FontStyle.wordmark(t);
            boolean deco = wf == FontStyle.DECO;
            String word = deco ? "WRAITH" : "Wraith";
            float spacing = deco ? 1.6f : 0f;
            float tw = FontRenderer.widthSpaced(word, spacing, wf);
            Render2D.pushAlpha(wordA);
            GlowRenderer.glow(ctx, -tw / 2f, -4f, tw, 8f, 4f, 14f, ColorUtil.withAlpha(t.glow, (0.14f * breathe + 0.2f * (1f - wordA))));
            float since = openT - wordAt;
            float phase = since < 0.6f ? since / 0.6f : ((since - 0.6f + 3f) % 6f) / 2.2f;
            if (deco) FontRenderer.drawShimmer(ctx, word, -tw / 2f, 0.6f, spacing, 0xFF3B2606, 0xFF3B2606, 0f, wf); // engraved shadow
            FontRenderer.drawShimmer(ctx, word, -tw / 2f, 0f, spacing,
                    deco ? dev.wraith.render.Gilding.GOLD : ColorUtil.lerp(t.text, t.accent, 0.45f),
                    deco ? dev.wraith.render.Gilding.PALE : ColorUtil.brighten(t.glow, 0.6f), phase, wf);
            Render2D.popAlpha();
            Render2D.setPhysicalScale(phys);
            dev.wraith.font.FontManager.setPhysicalScale(phys);
            ms.pop();
            // Nitro: the tag ignites under the wordmark (in the theme's colours; gold on Gilded Obsidian)
            float tagY = FontStyle.wordmark(t) == FontStyle.DECO ? 18f : 25f; // Cinzel capitals sit higher than the script
            if (WraithClient.get().settings().nitroTag.get())
            dev.wraith.render.NitroBadge.draw(ctx, cx, wy + WORD_Y + tagY + 4f, t, openT - wordAt - 0.12f, time, 1f);
        if (!nitroSounded && openT - wordAt - 0.12f >= -0.04f && WraithClient.get().settings().nitroTag.get()) {
            nitroSounded = true; // its hit (0.26 s in) lands on the tag's burst
            if (WraithClient.get().settings().nitroSound.get()) UiSounds.nitro();
        }
        }

        // items: rows shrink a little when the Combat sections are open on a short window
        float e = expand.update(combatExpanded ? 1f : 0f, dt);
        int mains = 0, children = 0;
        for (NavItem item : nav) {
            if (item.child()) children++;
            else mains++;
        }
        float available = wh - NAV_TOP - 14f - 9f;
        float rowH = MathUtil.clamp(available / (mains + children * 0.8f * e), 15f, ITEM_H);
        float y = wy + NAV_TOP;
        NavItem selected = null;
        for (NavItem item : nav) {
            if (item.dividerBefore) y += 9f;
            item.y = y;
            item.h = item.child() ? rowH * 0.8f * e : rowH;
            if (item.selected() && item.h > 2f) selected = item;
            y += item.h;
        }
        float ix = wx + 8f, iw = SIDEBAR - 16f;
        if (selected != null) {
            float sx = selected.child() ? ix + 12f : ix, sw = selected.child() ? iw - 12f : iw;
            if (pillY.get() < 0f) {
                pillY.set(selected.y);
                pillH.set(selected.h);
            }
            float py = pillY.update(selected.y, dt), ph = pillH.update(selected.h, dt);
            float pa = searching() ? 0.35f : 1f;
            float pr = Ui.r(Ui.R_CONTROL + 2f);
            Render2D.pushAlpha(pa);
            Render2D.batch(ctx, () -> {
                GlowRenderer.glow(ctx, sx, py + 1f, sw, ph - 2f, pr, 10f, ColorUtil.withAlpha(t.accent, 0.35f));
                float g = t.gild;
                Render2D.round(ctx, sx, py + 1f, sw, ph - 2f, pr, pr, pr, pr,
                        ColorUtil.lerp(ColorUtil.withAlpha(t.accentDeep, 0.75f), dev.wraith.render.Gilding.PALE, g),
                        ColorUtil.lerp(ColorUtil.withAlpha(t.accent, 0.55f), dev.wraith.render.Gilding.BRONZE, g), !(g > 0.5f));
                if (g > 0.01f) { // polished: light on the upper half, like a bevelled bar of gold
                    Render2D.gradientRect(ctx, sx + pr * 0.6f, py + 2f, sw - pr * 1.2f, (ph - 2f) * 0.45f,
                            ColorUtil.withAlpha(0xFFFFFFFF, 0.35f * g), ColorUtil.withAlpha(0xFFFFFFFF, 0.35f * g),
                            ColorUtil.withAlpha(0xFFFFFFFF, 0f), ColorUtil.withAlpha(0xFFFFFFFF, 0f));
                }
                Render2D.outline(ctx, sx, py + 1f, sw, ph - 2f, pr, 1f,
                        ColorUtil.lerp(ColorUtil.withAlpha(t.glow, 0.85f), dev.wraith.render.Gilding.PALE, g),
                        ColorUtil.lerp(ColorUtil.withAlpha(t.accent, 0.5f), dev.wraith.render.Gilding.SHADOW, g), true);
            });
            Render2D.popAlpha();
        }

        List<NavItem> items = nav;
        int navOver = -1;
        for (int i = 0; i < items.size(); i++) {
            NavItem item = items.get(i);
            if (item.h < 2f) continue;
            boolean sel = item == selected;
            boolean child = item.child();
            float x0 = child ? ix + 12f : ix, w0 = child ? iw - 12f : iw;
            boolean hv = mx >= x0 && mx < x0 + w0 && my >= item.y && my < item.y + item.h;
            if (hv && !sel) navOver = i;
            float ho = item.hover.update(hv && !sel ? 1f : 0f, dt);
            float icy = item.y + item.h / 2f;
            float a = child ? MathUtil.clamp01(e * 1.4f - 0.3f) : 1f;
            Render2D.pushAlpha(a);
            if (ho > 0.01f) Render2D.round(ctx, x0, item.y + 1f, w0, item.h - 2f, Ui.r(Ui.R_CONTROL + 2f), ColorUtil.withAlpha(t.text, 0.045f * ho));
            NavItem next = i + 1 < items.size() ? items.get(i + 1) : null;
            boolean nextSel = next == selected;
            if (!sel && !nextSel && next != null && !next.dividerBefore && !child && !(next.child() && next.h > 2f)) {
                Render2D.rect(ctx, ix + 6f, item.y + item.h - 0.5f, iw - 12f, 0.5f, ColorUtil.withAlpha(t.text, 0.06f));
            }
            if (child) {
                // tree line joining the sections to Combat
                Render2D.rect(ctx, ix + 7.5f, item.y, 0.75f, item.h, ColorUtil.withAlpha(t.accent, 0.18f));
            }
            if (item.dividerBefore) Render2D.rect(ctx, ix, item.y - 5f, iw, 0.75f, ColorUtil.withAlpha(t.accent, 0.18f));
            boolean parentOfSel = item.category == Category.COMBAT && !child && section != null && view == View.CATEGORY && category == Category.COMBAT;
            int onPill = ColorUtil.lerp(0xFFFFFFFF, 0xFF1A1206, t.gild); // dark ink on gold
            int fg = sel ? onPill : parentOfSel ? t.accent : ColorUtil.lerp(child ? t.textMuted : t.textSecondary, t.text, ho);
            int ic = sel ? onPill : ColorUtil.lerp(ColorUtil.lerp(t.textSecondary, t.accent, 0.55f), t.accent, Math.max(ho, parentOfSel ? 1f : 0f));
            float isz = child ? 9f : 11f;
            IconRenderer.draw(ctx, item.icon, x0 + 9f, icy - isz / 2f, isz, ic);
            FontRenderer.drawV(ctx, item.label, x0 + (child ? 23f : 27f) + ho * 1.5f, icy, fg, child ? FontStyle.LABEL : FontStyle.BODY);

            float right = ix + iw - 9f;
            if (sel) {
                IconRenderer.draw(ctx, Icon.BLOSSOM, right - 9f, icy - 4.5f, 9f, onPill, time * 25f);
            } else if (item.label.equals("Model")) {
                dev.wraith.model.Model md = dev.wraith.model.Models.current();
                FontRenderer.drawRight(ctx, md.title, right, icy, ColorUtil.lerp(t.textMuted, dev.wraith.model.ModelLook.shade(t, md), 0.75f), FontStyle.SMALL);
            } else if (item.label.equals("Configs")) {
                String active = FontRenderer.trim(WraithClient.get().config().active(), 46f, FontStyle.SMALL);
                FontRenderer.drawRight(ctx, active, right, icy, t.textMuted, FontStyle.SMALL);
            } else {
                if (!child) {
                    float rot = item.category == Category.COMBAT ? -90f * (1f - e) : -90f;
                    IconRenderer.draw(ctx, Icon.CHEVRON, right - 7f - ho * 1.5f, icy - 3.5f, 7f, ColorUtil.lerp(t.textMuted, t.accent, ho), rot);
                }
                int n = child ? WraithClient.get().modules().enabledCount(item.sectionOf)
                        : item.list == ListKind.ACTIVE ? listModules(ListKind.ACTIVE).size()
                        : item.list == ListKind.FAVORITES ? WraithClient.get().config().favorites().size()
                        : item.category != null && item.category != Category.CLIENT ? WraithClient.get().modules().enabledCount(item.category) : 0;
                if (n > 0) {
                    String s = Integer.toString(n);
                    float bw = Math.max(11f, FontRenderer.width(s, FontStyle.MONO) + 6f);
                    float bx = child ? right - bw : right - 14f - bw;
                    Render2D.round(ctx, bx, icy - 5f, bw, 10f, 5f, ColorUtil.withAlpha(t.accent, 0.16f));
                    FontRenderer.drawCentered(ctx, s, bx + bw / 2f, icy, t.accent, FontStyle.MONO);
                }
            }
            Render2D.popAlpha();
        }
        navHoverTick.update(navOver);
    }

    private void drawContent(DrawContext ctx, Theme t, float mx, float my, float dt) {
        float cx = wx + SIDEBAR + 16f;
        float cw = ww - SIDEBAR - 28f;
        float top = wy + 14f;

        // header
        float pa = pageAnim.get();
        Render2D.pushAlpha(0.35f + 0.65f * pa);
        String title = page.title();
        FontRenderer.draw(ctx, title, cx, top + 1f, t.text, FontStyle.HEADER);
        FontRenderer.draw(ctx, page.subtitle(), cx, top + 17f, t.textMuted, FontStyle.SMALL);
        Render2D.popAlpha();

        float sw = Math.min(170f, cw * 0.4f);
        search.setBounds(cx + cw - sw - 6f, top + 1f, sw, 20f);
        search.render(ctx, mx, my, dt);
        if (!search.isFocused() && search.getText().isEmpty()) {
            String hint = "Ctrl F";
            FontRenderer.drawRight(ctx, hint, search.x + search.w - 7f, search.y + search.h / 2f, ColorUtil.withAlpha(t.textMuted, 0.8f), FontStyle.MONO);
        }

        // page
        float py = wy + HEADER;
        float ph = wh - HEADER - 10f;
        Render2D.pushAlpha(pa);
        float slide = (1f - pa) * 8f;
        page.render(ctx, cx, py + slide, cw, ph - slide, mx, my, dt);
        Render2D.popAlpha();
    }

    // ------------------------------------------------------------------ input

    @Override
    protected boolean onMouseClicked(double mx, double my, int button) {
        if (search.mouseClicked(mx, my, button)) return true;
        float ix = wx + 8f, iw = SIDEBAR - 16f;
        if (button == 0) {
            for (NavItem item : nav) {
                if (item.h < 2f) continue;
                float x0 = item.child() ? ix + 12f : ix;
                if (mx >= x0 && mx < ix + iw && my >= item.y && my < item.y + item.h) {
                    if (item.category == Category.COMBAT && !item.child()) {
                        if (item.selected() && !searching()) UiSounds.click(); // folding its sections
                        else UiSounds.page();
                        item.action.run(); // Combat folds/unfolds its sections even when selected
                        return true;
                    }
                    if (!item.selected() || searching()) {
                        UiSounds.page();
                        item.action.run();
                    }
                    return true;
                }
            }
        }
        return page.mouseClicked(mx, my, button);
    }

    @Override
    protected boolean onMouseScrolled(double mx, double my, double amount) {
        return page.mouseScrolled(mx, my, amount);
    }

    @Override
    protected boolean onKeyPressed(int key, int scancode, int modifiers) {
        boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        if (ctrl && key == GLFW.GLFW_KEY_F) {
            search.focus();
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && GuiState.overlay != null) {
            GuiState.overlay = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && !search.getText().isEmpty()) {
            search.setText("");
            return true;
        }
        if (page.keyPressed(key, scancode, modifiers)) return true;
        ClickGuiModule gui = WraithClient.get().modules().get(ClickGuiModule.class);
        if (GuiState.focused == null && gui.keybind.get().matchesKey(key) && System.currentTimeMillis() - openedAt() > 150) {
            close();
            return true;
        }
        return false;
    }

    @Override
    protected boolean onCharTyped(char c, int modifiers) {
        if (page.charTyped(c, modifiers)) return true;
        if (GuiState.focused == null && WraithClient.get().settings().searchOnType.get() && !Character.isWhitespace(c) && c >= 32) {
            search.focus();
            search.charTyped(c, modifiers);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Mouse keybind for the menu itself closes it (e.g. a side button).
        ClickGuiModule gui = WraithClient.get().modules().get(ClickGuiModule.class);
        if (GuiState.focused == null && gui.keybind.get().matchesMouse(button) && button > GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            close();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

}
