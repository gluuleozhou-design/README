package dev.wraith.module.impl.combat;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;

/**
 * Right click while holding a totem in your hotbar: place an anchor, charge it with
 * glowstone and detonate it by swapping back to the totem. The work is done by
 * {@link dev.wraith.combat.AnchorController}; this class holds the settings.
 */
public final class AnchorMacro extends Module {
    public final NumberSetting stepDelay = add(new NumberSetting("Step delay",
            "Ticks between place, charge and detonate. 1 is the fastest a player can do it: a 3-tick anchor", 1, 1, 4, 1).suffix(" ticks"));
    public final NumberSetting charges = add(new NumberSetting("Charges", "Glowstone charges before detonating (one right click per tick each, like your finger)", 1, 1, 4, 1));
    public final BooleanSetting detonate = add(new BooleanSetting("Detonate", "Swap back to the totem and blow the anchor", true));
    public final BooleanSetting useExisting = add(new BooleanSetting("Use existing anchors",
            "Right clicking an anchor that's already placed charges and detonates it", true));
    public final BooleanSetting stack = add(new BooleanSetting("Stack while spamming",
            "Spam on the anchor that just went off and the next one is air placed straight into its spot (the click lands on the anchor you still see, the server puts the new one there), charged and popped without waiting for anything: no gap between anchors at any ping",
            true));
    public final BooleanSetting aimAssist = add(new BooleanSetting("Aim assist",
            "If your crosshair slips off the anchor mid-macro, glide back onto it instead of stopping", true));
    public final ModeSetting popGuard = nitro(new ModeSetting("Pop guard",
            "Checks the blast against your health right before it goes off. Lethal: never when it would kill you with no totem in hand. Never pop: not when it would pop you either. The anchor stays charged",
            "Lethal", "Off", "Lethal", "Never pop"));
    public final BooleanSetting warn = add(new BooleanSetting("Warn on missing items", "Notify when anchors or glowstone aren't in your hotbar", true));

    public AnchorMacro() {
        super("Anchor Macro", "Right click on your hotbar totem to place, charge and pop an anchor", Category.COMBAT);
        icon(Icon.ANCHOR_BLOCK);
        sections(Section.CRYSTAL);
        inline(stepDelay);
    }

    @Override
    protected void onDisable() { dev.wraith.combat.AnchorController.cancel(); }

    @Override
    /** Your number keys for the run: anchor › glowstone › totem. */
    public String getSuffix() { return dev.wraith.combat.KeyPlans.anchorCompact(false); }
}
