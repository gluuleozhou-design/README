package dev.wraith.module.impl.combat;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;

/**
 * Hold your totem (or totem slot) and press left + right mouse together: place and charge an
 * anchor, put glowstone between you and it (straight or diagonally, depending on where you
 * stand), then detonate from a face the shield doesn't cover. The camera is already turning
 * towards each next target while the previous step goes out.
 */
public final class SafeAnchor extends Module {
    public final NumberSetting chordWindow = add(new NumberSetting("Chord window",
            "How close together the left and right clicks must be (either can come first)", 140, 40, 250, 5).suffix(" ms"));
    public final NumberSetting stepDelay = add(new NumberSetting("Step delay", "Ticks between the steps of a safe anchor (1 = as fast as a player can)", 1, 1, 3, 1).suffix(" ticks"));
    public final BooleanSetting diagonal = add(new BooleanSetting("Diagonal shields",
            "Shield on the diagonal when you stand off the anchor's corner", true));
    public final ModeSetting extend = add(new ModeSetting("Extend", "Place the anchor one block past where you look and shield the spot you looked at",
            "When needed", "Off", "When needed", "Always"));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How quick the mouse flicks are (90 = a quick player, 130 = a fast one)", 125, 30, 210, 5));
    public final NumberSetting smoothing = add(new NumberSetting("Smoothing", "How softly the camera settles on its target", 0.25, 0, 1, 0.05));
    public final BooleanSetting humanize = add(new BooleanSetting("Humanize", "Vary aim points and speed slightly every time", true));
    public final BooleanSetting returnAim = add(new BooleanSetting("Return aim", "Glide back to where you were looking afterwards (any mouse movement cancels it)", false));
    public final NumberSetting timeout = add(new NumberSetting("Aim timeout", "Give up if a clear angle isn't found in time", 8, 3, 20, 1).suffix(" ticks"));

    public SafeAnchor() {
        super("Safe Anchor", "Left + right click on your totem: shielded anchor from a safe angle", Category.COMBAT);
        icon(Icon.SAFE_ANCHOR);
        sections(Section.CRYSTAL);
        inline(stepDelay);
    }

    @Override
    protected void onDisable() { dev.wraith.combat.AnchorController.cancel(); }

    /** Your number keys for the run: anchor › glowstone › glowstone shield › totem. */
    @Override
    public String getSuffix() { return dev.wraith.combat.KeyPlans.anchorCompact(true); }
}
