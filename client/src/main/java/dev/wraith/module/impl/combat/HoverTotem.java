package dev.wraith.module.impl.combat;

import dev.wraith.hook.Accessors;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Totems;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;

import java.util.concurrent.ThreadLocalRandom;

/**
 * In your inventory, hovering a totem moves it to wherever one is missing: offhand first,
 * then your hotbar totem slot. One move per hover; the cursor must leave the slot first.
 */
public final class HoverTotem extends Module {
    public final NumberSetting slot = add(new NumberSetting("Totem slot", "Hotbar slot for your hotbar totem (0 = learn it automatically)", 0, 0, 9, 1));
    public final BooleanSetting offhand = add(new BooleanSetting("Refill offhand", "Move hovered totems to your offhand", true));
    public final BooleanSetting hotbar = add(new BooleanSetting("Refill hotbar", "Move hovered totems to your totem slot", true));
    public final ModeSetting priority = add(new ModeSetting("Priority", "Which one is filled first when both need a totem", "Offhand", "Offhand", "Hotbar"));
    public final BooleanSetting replaceOffhand = add(new BooleanSetting("Replace offhand item", "Swap out whatever non-totem item is in your offhand", true));
    public final BooleanSetting replaceSlot = add(new BooleanSetting("Replace totem slot item", "Swap out a non-totem item sitting in your totem slot", true));
    public final BooleanSetting fromHotbar = add(new BooleanSetting("Take from hotbar", "Also use totems sitting in other hotbar slots", false));
    public final NumberSetting hoverTime = add(new NumberSetting("Hover time", "How long a totem must be hovered before it moves", 40, 25, 250, 5).suffix(" ms"));
    public final NumberSetting delay = add(new NumberSetting("Delay", "Minimum time between two moves", 90, 30, 400, 5).suffix(" ms"));
    public final NumberSetting random = add(new NumberSetting("Random delay", "Extra random time added to each delay", 25, 0, 150, 5).suffix(" ms"));
    public final BooleanSetting switchOnPop = add(new BooleanSetting("Switch on pop",
            "Select your hotbar totem the moment your offhand totem pops", true));

    private Slot hovered, lastMoved;
    private long hoverSince, nextAction;

    public HoverTotem() {
        super("Hover Totem", "Hover totems in your inventory to refill offhand and hotbar", Category.COMBAT);
        icon(Icon.CURSOR);
        sections(Section.CRYSTAL, Section.NETH_POT);
    }

    @Override
    protected void onFrame(float dt) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null || !(mc.currentScreen instanceof InventoryScreen screen)) {
            hovered = null;
            lastMoved = null;
            return;
        }
        // Auto Totem is already working in this inventory.
        if (dev.wraith.WraithClient.get().modules().get(AutoTotem.class).isBusy()) return;
        ScreenHandler handler = screen.getScreenHandler();
        if (!handler.getCursorStack().isEmpty()) return;
        Slot s = Accessors.focusedSlot(screen);
        if (s != lastMoved) lastMoved = null;
        if (s == null || s.inventory != p.getInventory() || !InvUtil.isTotem(s.getStack()) || s == lastMoved) {
            hovered = null;
            return;
        }
        int idx = s.getIndex(); // 0-8 hotbar, 9-35 main, 36-39 armour, 40 offhand
        int hot = Totems.hotbarSlot();
        if (idx >= 36 || idx == hot || (idx < 9 && !fromHotbar.get())) return;
        long now = System.currentTimeMillis();
        if (s != hovered) {
            hovered = s;
            hoverSince = now;
        }
        if (now - hoverSince < hoverTime.getInt() || now < nextAction || !dev.wraith.combat.InventoryGate.safeToClick()) return;

        boolean needOff = offhand.get() && Totems.offhandNeeds(replaceOffhand.get());
        boolean needHot = hotbar.get() && Totems.hotbarNeeds(replaceSlot.get());
        int button;
        if (priority.is("Offhand")) button = needOff ? 40 : needHot ? hot : -1;
        else button = needHot ? hot : needOff ? 40 : -1;
        if (button < 0) return;

        // press your swap-hands key (offhand) or the totem slot's number key over the hovered totem
        var key = button == 40 ? mc.options.swapHandsKey : mc.options.hotbarKeys[button];
        if (!dev.wraith.combat.Input.inScreen(key)) return;
        dev.wraith.combat.InventoryGate.clicked();
        int extra = random.getInt() > 0 ? ThreadLocalRandom.current().nextInt(random.getInt() + 1) : 0;
        nextAction = now + delay.getInt() + extra;
        hovered = null;
        lastMoved = s;
    }

    /** Server reported a totem pop for us (before the inventory update arrives). */
    public void onTotemPop() {
        if (!isEnabled() || !switchOnPop.get() || !Totems.offhandJustPopped()) return;
        schedulePopSwitch();
    }

    // ---- switch on pop, at human speed: nobody's hand moves the instant a totem pops
    /** The fastest a person reacts to something they didn't know was coming (the sprint false-start line). */
    public static final int REACTION_FLOOR_MS = 100;
    private static long popSwitchAt;

    /** Select the hotbar totem a human reaction after now (100 ms and a little). */
    public static void schedulePopSwitch() {
        long at = System.currentTimeMillis() + REACTION_FLOOR_MS + ThreadLocalRandom.current().nextInt(0, 31);
        if (popSwitchAt == 0 || at < popSwitchAt) popSwitchAt = at;
    }

    /** Every tick: does a scheduled switch on pop once its reaction time is up. */
    public static void tickPopSwitch() {
        if (popSwitchAt == 0 || System.currentTimeMillis() < popSwitchAt) return;
        var mc = MinecraftClient.getInstance();
        if (mc.currentScreen != null || System.currentTimeMillis() - popSwitchAt > 600) {
            popSwitchAt = 0; // an inventory is open (or it's been too long): not any more
            return;
        }
        int before = mc.player == null ? -1 : mc.player.getInventory().selectedSlot;
        selectHotbarTotem();
        if (mc.player == null || mc.player.getInventory().selectedSlot != before || InvUtil.isTotem(mc.player.getMainHandStack())) popSwitchAt = 0;
    }

    static void selectHotbarTotem() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return;
        int hot = Totems.hotbarSlot();
        if (hot < 0 || !InvUtil.isTotem(p.getInventory().getStack(hot))) hot = InvUtil.findHotbar(Items.TOTEM_OF_UNDYING, -1);
        if (hot >= 0 && InvUtil.canSwitch(hot)) InvUtil.select(hot); // never on top of another module's switch this tick
    }

    @Override
    public void onWorldChange() {
        hovered = null;
        lastMoved = null;
    }
}
