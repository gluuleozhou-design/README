package dev.wraith.gui;

import dev.wraith.WraithClient;
import dev.wraith.animation.Smooth;
import dev.wraith.font.FontRenderer;
import dev.wraith.font.FontStyle;
import dev.wraith.gui.widget.Button;
import dev.wraith.gui.widget.ToggleSwitch;
import dev.wraith.hud.HudElement;
import dev.wraith.hud.HudManager;
import dev.wraith.render.GlowRenderer;
import dev.wraith.render.Icon;
import dev.wraith.render.Render2D;
import dev.wraith.theme.Theme;
import dev.wraith.theme.Ui;
import dev.wraith.util.ColorUtil;
import dev.wraith.util.MathUtil;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.List;

/**
 * Drag HUD elements around, with snapping guides to screen edges, centres and other
 * elements. Drag the corner handle or scroll to resize; right click hides or shows.
 */
public final class HudEditorScreen extends WraithScreen {
    private static final float SNAP = 4f, HANDLE = 5f;

    private final HudManager hud = WraithClient.get().hud();
    private final Button reset = new Button("Reset", Icon.RESET, Button.Kind.SECONDARY, () -> hud.resetPositions());
    private final Button done = new Button("Done", Icon.CHECK, Button.Kind.PRIMARY, this::close);
    private final ToggleSwitch snapSwitch = new ToggleSwitch();
    private final Smooth toolbarHover = new Smooth(0f, 12f);

    private HudElement dragging, resizing, selected;
    private float grabX, grabY, startScale, startW;
    private Float guideX, guideY;
    private float snapX, snapY, snapW;

    public HudEditorScreen(Screen parent) {
        super(Text.literal("HUD editor"), parent);
    }

    @Override
    protected boolean usesUiScale() { return false; }

    @Override
    protected boolean wantsBlur() { return false; }

    @Override
    protected float dimStrength() { return 0.45f; }

    private boolean snapping() { return WraithClient.get().settings().snapToGuides.get(); }

    @Override
    protected void renderContent(DrawContext ctx, float mx, float my, float dt) {
        Theme t = Ui.theme();
        float sw = uiW, sh = uiH;

        // guides: centre lines and thirds, very faint
        Render2D.batch(ctx, () -> {
            int faint = ColorUtil.withAlpha(t.accent, 0.07f);
            Render2D.rect(ctx, sw / 2f - 0.25f, 0, 0.5f, sh, faint);
            Render2D.rect(ctx, 0, sh / 2f - 0.25f, sw, 0.5f, faint);
            int fainter = ColorUtil.withAlpha(t.text, 0.035f);
            Render2D.rect(ctx, sw / 3f, 0, 0.5f, sh, fainter);
            Render2D.rect(ctx, sw * 2f / 3f, 0, 0.5f, sh, fainter);
            Render2D.rect(ctx, 0, sh / 3f, sw, 0.5f, fainter);
            Render2D.rect(ctx, 0, sh * 2f / 3f, sw, 0.5f, fainter);
        });

        hud.render(ctx, true);

        // element frames
        HudElement hover = elementAt(mx, my);
        for (HudElement e : hud.getElements()) {
            float ex = e.getX(sw), ey = e.getY(sh), ew = e.scaledWidth(), eh = e.scaledHeight();
            boolean active = e == hover || e == dragging || e == resizing || e == selected;
            float k = active ? 1f : 0.35f;
            int frame = e.isVisible() ? ColorUtil.withAlpha(t.accent, 0.55f * k) : ColorUtil.withAlpha(t.textMuted, 0.5f * k);
            Render2D.batch(ctx, () -> {
                if (e == selected || e == dragging) GlowRenderer.glow(ctx, ex - 2f, ey - 2f, ew + 4f, eh + 4f, 3f, 6f, ColorUtil.withAlpha(t.accent, 0.2f));
                Render2D.outline(ctx, ex - 2f, ey - 2f, ew + 4f, eh + 4f, 3f, 1f, frame);
                if (active) {
                    Render2D.round(ctx, ex + ew - HANDLE / 2f + 2f, ey + eh - HANDLE / 2f + 2f, HANDLE, HANDLE, 1.5f, t.accent);
                }
            });
            if (active) {
                String label = e.getName() + (e.isVisible() ? "" : " (hidden)") + "  " + Math.round(e.scale.getFloat() * 100f) + "%";
                float lw = FontRenderer.width(label, FontStyle.SMALL) + 8f;
                float lx = MathUtil.clamp(ex - 2f, 2f, sw - lw - 2f);
                float ly = ey - 15f < 2f ? ey + eh + 4f : ey - 15f;
                Render2D.batch(ctx, () -> Render2D.round(ctx, lx, ly, lw, 11f, 3f, ColorUtil.withAlpha(t.background, 0.85f)));
                FontRenderer.drawV(ctx, label, lx + 4f, ly + 5.5f, t.text, FontStyle.SMALL);
            }
        }

        // snap guides
        if (dragging != null && (guideX != null || guideY != null)) {
            Render2D.batch(ctx, () -> {
                int c = ColorUtil.withAlpha(t.glow, 0.8f);
                if (guideX != null) Render2D.rect(ctx, guideX - 0.5f, 0, 1f, sh, c);
                if (guideY != null) Render2D.rect(ctx, 0, guideY - 0.5f, sw, 1f, c);
            });
        }

        drawToolbar(ctx, t, mx, my, dt, sw);
    }

    private void drawToolbar(DrawContext ctx, Theme t, float mx, float my, float dt, float sw) {
        float bh = 26f;
        String title = "HUD editor";
        String hint = "Drag to move, scroll to resize, right click to hide";
        float hintW = FontRenderer.width(hint, FontStyle.SMALL);
        float bw = Math.max(FontRenderer.width(title, FontStyle.BODY), hintW) + 20f + 160f;
        float bx = (sw - bw) / 2f, by = 8f;
        boolean hv = MathUtil.inside(mx, my, bx, by, bw, bh);
        float ho = toolbarHover.update(hv ? 1f : 0f, dt);
        float r = Ui.r(Ui.R_PANEL);
        Render2D.batch(ctx, () -> {
            Render2D.shadow(ctx, bx, by, bw, bh, r, 12f, ColorUtil.withAlpha(0xFF000000, 0.45f));
            Render2D.roundGradient(ctx, bx, by, bw, bh, r, ColorUtil.withAlpha(t.raised, 0.95f), ColorUtil.withAlpha(t.surface, 0.95f), true);
            Render2D.outline(ctx, bx, by, bw, bh, r, 1f, ColorUtil.withAlpha(t.accent, 0.25f + 0.15f * ho));
        });
        FontRenderer.drawV(ctx, title, bx + 10f, by + 9f, t.text, FontStyle.BODY);
        FontRenderer.drawV(ctx, hint, bx + 10f, by + 18.5f, t.textMuted, FontStyle.SMALL);

        float right = bx + bw - 6f;
        float dw = done.preferredWidth();
        done.setBounds(right - dw, by + 4f, dw, bh - 8f);
        right -= dw + 4f;
        float rw = reset.preferredWidth();
        reset.setBounds(right - rw, by + 4f, rw, bh - 8f);
        right -= rw + 10f;
        snapW = 20f;
        snapX = right - snapW;
        snapY = by + bh / 2f - 5.5f;
        snapSwitch.render(ctx, t, snapX, snapY, snapW, 11f, snapping(), MathUtil.inside(mx, my, snapX, snapY, snapW, 11f), dt);
        FontRenderer.drawRight(ctx, "Snap", snapX - 5f, by + bh / 2f, t.textSecondary, FontStyle.SMALL);
        done.render(ctx, mx, my, dt);
        reset.render(ctx, mx, my, dt);
    }

    private HudElement elementAt(double mx, double my) {
        List<HudElement> list = hud.getElements();
        for (int i = list.size() - 1; i >= 0; i--) {
            HudElement e = list.get(i);
            float ex = e.getX(uiW), ey = e.getY(uiH);
            if (MathUtil.inside(mx, my, ex - 2f, ey - 2f, e.scaledWidth() + 4f + HANDLE, e.scaledHeight() + 4f + HANDLE)) return e;
        }
        return null;
    }

    @Override
    protected boolean onMouseClicked(double mx, double my, int button) {
        if (done.mouseClicked(mx, my, button) || reset.mouseClicked(mx, my, button)) return true;
        if (button == 0 && MathUtil.inside(mx, my, snapX - 24f, snapY - 3f, snapW + 27f, 17f)) {
            WraithClient.get().settings().snapToGuides.toggle();
            UiSounds.toggle(snapping());
            return true;
        }
        HudElement e = elementAt(mx, my);
        if (e == null) {
            selected = null;
            return false;
        }
        selected = e;
        if (button == 1) {
            e.setVisible(!e.isVisible());
            UiSounds.toggle(e.isVisible());
            return true;
        }
        if (button != 0) return true;
        float ex = e.getX(uiW), ey = e.getY(uiH);
        float hx = ex + e.scaledWidth() + 2f, hy = ey + e.scaledHeight() + 2f;
        if (Math.abs(mx - hx) <= HANDLE && Math.abs(my - hy) <= HANDLE) {
            resizing = e;
            startScale = e.scale.getFloat();
            startW = Math.max(4f, (float) (mx - ex));
        } else {
            dragging = e;
            grabX = (float) (mx - ex);
            grabY = (float) (my - ey);
        }
        return true;
    }

    @Override
    protected boolean onMouseDragged(double mx, double my, int button) {
        if (resizing != null) {
            float ex = resizing.getX(uiW);
            float ratio = Math.max(0.1f, (float) (mx - ex)) / startW;
            resizing.scale.set((double) Math.round(startScale * ratio * 20f) / 20.0);
            return true;
        }
        if (dragging == null) return false;
        float w = dragging.scaledWidth(), h = dragging.scaledHeight();
        float nx = (float) mx - grabX, ny = (float) my - grabY;
        guideX = null;
        guideY = null;
        if (snapping()) {
            float[] xs = {HudElement.MARGIN, uiW / 2f, uiW - HudElement.MARGIN};
            float[] ys = {HudElement.MARGIN, uiH / 2f, uiH - HudElement.MARGIN};
            float best = SNAP + 1f;
            // left edge, centre, right edge of the dragged element against screen lines
            for (float line : xs) {
                for (int edge = 0; edge < 3; edge++) {
                    float pos = nx + w * edge / 2f;
                    float d = Math.abs(pos - line);
                    if (d < best) { best = d; guideX = line; }
                }
            }
            for (HudElement o : hud.getElements()) {
                if (o == dragging || !o.isVisible()) continue;
                float ox = o.getX(uiW), ow = o.scaledWidth();
                float[] lines = {ox, ox + ow / 2f, ox + ow};
                for (float line : lines) {
                    for (int edge = 0; edge < 3; edge++) {
                        float d = Math.abs(nx + w * edge / 2f - line);
                        if (d < best) { best = d; guideX = line; }
                    }
                }
            }
            if (guideX != null) {
                float g = guideX;
                float bestEdge = 0;
                float bd = Float.MAX_VALUE;
                for (int edge = 0; edge < 3; edge++) {
                    float d = Math.abs(nx + w * edge / 2f - g);
                    if (d < bd) { bd = d; bestEdge = edge; }
                }
                nx = g - w * bestEdge / 2f;
            }
            best = SNAP + 1f;
            for (float line : ys) {
                for (int edge = 0; edge < 3; edge++) {
                    float d = Math.abs(ny + h * edge / 2f - line);
                    if (d < best) { best = d; guideY = line; }
                }
            }
            for (HudElement o : hud.getElements()) {
                if (o == dragging || !o.isVisible()) continue;
                float oy = o.getY(uiH), oh = o.scaledHeight();
                float[] lines = {oy, oy + oh / 2f, oy + oh};
                for (float line : lines) {
                    for (int edge = 0; edge < 3; edge++) {
                        float d = Math.abs(ny + h * edge / 2f - line);
                        if (d < best) { best = d; guideY = line; }
                    }
                }
            }
            if (guideY != null) {
                float g = guideY;
                float bestEdge = 0;
                float bd = Float.MAX_VALUE;
                for (int edge = 0; edge < 3; edge++) {
                    float d = Math.abs(ny + h * edge / 2f - g);
                    if (d < bd) { bd = d; bestEdge = edge; }
                }
                ny = g - h * bestEdge / 2f;
            }
        }
        dragging.setPosition(nx, ny, uiW, uiH);
        return true;
    }

    @Override
    protected boolean onMouseReleased(double mx, double my, int button) {
        if (dragging != null || resizing != null) {
            dragging = null;
            resizing = null;
            guideX = null;
            guideY = null;
            WraithClient.get().config().markDirty();
            return true;
        }
        return false;
    }

    @Override
    protected boolean onMouseScrolled(double mx, double my, double amount) {
        HudElement e = elementAt(mx, my);
        if (e == null) return false;
        e.scale.set(e.scale.get() + (amount > 0 ? 0.05 : -0.05));
        selected = e;
        return true;
    }
}
