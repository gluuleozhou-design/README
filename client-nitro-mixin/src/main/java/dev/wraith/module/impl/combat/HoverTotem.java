package dev.wraith.module.impl.combat;

import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Totems;
import dev.wraith.mixin.HandledScreenAccessor;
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
    public final ModeSetting priority = nitro(new ModeSetting("Priority",
            "Which one is filled first when both need a totem. Smart fills an empty offhand, then an empty totem slot, and only then swaps out items (an empty offhand always wins when you're in danger)",
            "Smart", "Smart", "Offhand", "Hotbar"));
    public final BooleanSetting replaceOffhand = add(new BooleanSetting("Replace offhand item", "Swap out whatever non-totem item is in your offhand", true));
    public final BooleanSetting replaceSlot = add(new BooleanSetting("Replace totem slot item", "Swap out a non-totem item sitting in your totem slot", true));
    public final BooleanSetting fromHotbar = add(new BooleanSetting("Take from hotbar", "Also use totems sitting in other hotbar slots", false));
    public final NumberSetting hoverTime = add(new NumberSetting("Hover time", "How long a totem must be hovered before it moves", 40, 25, 250, 5).suffix(" ms"));
    public final NumberSetting delay = add(new NumberSetting("Delay", "Minimum time between two moves", 90, 30, 400, 5).suffix(" ms"));
    public final NumberSetting random = add(new NumberSetting("Random delay", "Extra random time added to each delay", 25, 0, 150, 5).suffix(" ms"));
    public final BooleanSetting switchOnPop = add(new BooleanSetting("Switch on pop",
            "Select your hotbar totem the moment your offhand totem pops", true));

    public final BooleanSetting overlay = nitro(new BooleanSetting("Inventory overlay",
            "Mark movable totems, show the hover timer filling and where the next totem will land", true));

    private Slot hovered, lastMoved;
    private long hoverSince, nextAction;
    private int moves;
    /** Where the next hovered totem would go: 40 = offhand, 0-8 = hotbar, -1 = nowhere. */
    private int target = -1;
    private long movedAt;
    private Slot movedFrom;

    public HoverTotem() {
        super("Hover Totem", "Hover totems in your inventory to refill offhand and hotbar", Category.COMBAT);
        icon(Icon.CURSOR);
        sections(Section.CRYSTAL, Section.NETH_POT);
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (screen instanceof InventoryScreen inv)
                net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.afterRender(screen)
                        .register((scr, ctx, mx, my, delta) -> drawOverlay(inv, ctx));
        });
    }

    /**
     * Where a totem should go now. Smart: an empty offhand first, then an empty totem slot, and only
     * then the swaps that push an item out (offhand before totem slot). In danger an offhand that
     * needs a totem always comes first, whatever it holds.
     */
    private int pickTarget(ClientPlayerEntity p) {
        int hot = Totems.hotbarSlot();
        boolean needOff = offhand.get() && Totems.offhandNeeds(replaceOffhand.get());
        boolean needHot = hotbar.get() && hot >= 0 && Totems.hotbarNeeds(replaceSlot.get());
        if (!needOff && !needHot) return -1;
        if (!needOff) return hot;
        if (!needHot) return 40;
        if (priority.is("Offhand")) return 40;
        if (priority.is("Hotbar")) return hot;
        boolean offEmpty = p.getOffHandStack().isEmpty();
        boolean hotEmpty = p.getInventory().getStack(hot).isEmpty();
        if (offEmpty || dangerous(p)) return 40;
        return hotEmpty ? hot : 40;
    }

    private static boolean dangerous(ClientPlayerEntity p) {
        float hp = p.getHealth() + p.getAbsorptionAmount();
        return hp <= 8f || dev.wraith.model.Sense.threat() >= hp - 1f;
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
        Slot s = ((HandledScreenAccessor) screen).wraith$getFocusedSlot();
        if (s != lastMoved) lastMoved = null;
        target = pickTarget(p);
        if (s == null || !movable(s, p) || s == lastMoved) {
            hovered = null;
            return;
        }
        long now = System.currentTimeMillis();
        if (s != hovered) {
            hovered = s;
            hoverSince = now;
        }
        if (now - hoverSince < hoverTime.getInt() || now < nextAction || !dev.wraith.combat.InventoryGate.safeToClick()) return;

        int button = target;
        if (button < 0) return;

        // press your swap-hands key (offhand) or the totem slot's number key over the hovered totem
        var key = button == 40 ? mc.options.swapHandsKey : mc.options.hotbarKeys[button];
        if (!dev.wraith.combat.Input.inScreen(key)) return;
        dev.wraith.combat.InventoryGate.clicked();
        int extra = random.getInt() > 0 ? ThreadLocalRandom.current().nextInt(random.getInt() + 1) : 0;
        nextAction = now + delay.getInt() + extra;
        hovered = null;
        lastMoved = s;
        moves++;
        movedAt = now;
        movedFrom = s;
    }

    /** A totem in your own inventory that this module may move (not the offhand or the totem slot itself). */
    private boolean movable(Slot s, ClientPlayerEntity p) {
        if (s.inventory != p.getInventory() || !InvUtil.isTotem(s.getStack())) return false;
        int idx = s.getIndex(); // 0-8 hotbar, 9-35 main, 36-39 armour, 40 offhand
        return idx < 36 && idx != Totems.hotbarSlot() && (idx >= 9 || fromHotbar.get());
    }

    // ------------------------------------------------------------------ overlay

    /**
     * Drawn over the inventory: a soft ring on each totem that can move, the hovered one's timer
     * filling as you hold it, a pulsing marker on the slot it will land in, and a short flash
     * when a move goes through. All in the theme's colours.
     */
    private void drawOverlay(InventoryScreen screen, net.minecraft.client.gui.DrawContext ctx) {
        if (!isEnabled() || !overlay.get()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null) return;
        var t = dev.wraith.theme.Ui.theme();
        var acc = (HandledScreenAccessor) screen;
        float ox = acc.wraith$getX(), oy = acc.wraith$getY();
        long now = System.currentTimeMillis();
        float time = (now % 100_000L) / 1000f;
        int tgt = pickTarget(p);
        dev.wraith.render.Render2D.begin((float) mc.getWindow().getScaleFactor());
        dev.wraith.render.Render2D.batch(ctx, () -> {
            Slot dest = null;
            for (Slot s : screen.getScreenHandler().slots) {
                if (s.inventory != p.getInventory()) continue;
                float cx = ox + s.x + 8f, cy = oy + s.y + 8f;
                if (tgt >= 0 && s.getIndex() == tgt) dest = s;
                if (tgt < 0 || !movable(s, p) || s == lastMoved) continue;
                dev.wraith.render.Render2D.ring(ctx, cx, cy, 8.6f, 0.7f, dev.wraith.util.ColorUtil.withAlpha(t.accent, 0.42f));
                if (s == hovered) {
                    float k = Math.min(1f, (now - hoverSince) / (float) Math.max(1, hoverTime.getInt()));
                    dev.wraith.render.Render2D.glow(ctx, cx - 8f, cy - 8f, 16f, 16f, 3f, 4f, dev.wraith.util.ColorUtil.withAlpha(t.glow, 0.35f * k));
                    dev.wraith.render.Render2D.arc(ctx, cx, cy, 9.4f, 1.3f, -90f, -90f + 360f * k, t.glow);
                }
            }
            if (dest != null) {
                float cx = ox + dest.x + 8f, cy = oy + dest.y + 8f;
                float pulse = 0.5f + 0.5f * (float) Math.sin(time * 5.2f);
                dev.wraith.render.Render2D.glow(ctx, cx - 8f, cy - 8f, 16f, 16f, 2f, 3f + 2f * pulse,
                        dev.wraith.util.ColorUtil.withAlpha(t.glow, 0.22f + 0.18f * pulse));
                dev.wraith.render.Render2D.outline(ctx, cx - 8.5f, cy - 8.5f, 17f, 17f, 2f, 0.8f,
                        dev.wraith.util.ColorUtil.withAlpha(t.accent, 0.55f + 0.35f * pulse));
                // a little arrow tip under the target slot
                dev.wraith.render.Render2D.triangle(ctx, cx - 2.4f, cy + 11.5f, cx + 2.4f, cy + 11.5f, cx, cy + 9.6f,
                        dev.wraith.util.ColorUtil.withAlpha(t.glow, 0.6f + 0.4f * pulse));
            }
            float since = (now - movedAt) / 1000f;
            if (movedFrom != null && since < 0.45f) { // the move went through: a ring expands off the slot
                float k = since / 0.45f;
                float cx = ox + movedFrom.x + 8f, cy = oy + movedFrom.y + 8f;
                dev.wraith.render.Render2D.ring(ctx, cx, cy, 8f + 9f * k, 1.4f * (1f - k) + 0.3f,
                        dev.wraith.util.ColorUtil.withAlpha(t.glow, 0.8f * (1f - k)));
            }
        });
        // the count, above the inventory
        int n = AutoTotem.totemCount(p);
        String label = n == 1 ? "1 totem" : n + " totems";
        int col = n == 0 ? t.danger : n <= 2 ? dev.wraith.util.ColorUtil.lerp(t.danger, t.text, 0.4f) : t.text;
        float tw = dev.wraith.font.FontRenderer.width(label, dev.wraith.font.FontStyle.LABEL);
        float lx = ox + 176f - tw - 4f, ly = oy - 11f;
        dev.wraith.render.Render2D.round(ctx, lx - 5f, ly - 1.5f, tw + 10f, 10f, 5f, dev.wraith.util.ColorUtil.withAlpha(t.surface, 0.86f));
        dev.wraith.render.Render2D.outline(ctx, lx - 5f, ly - 1.5f, tw + 10f, 10f, 5f, 0.6f, dev.wraith.util.ColorUtil.withAlpha(t.accent, 0.5f));
        dev.wraith.font.FontRenderer.draw(ctx, label, lx, ly + 1.2f, col, dev.wraith.font.FontStyle.LABEL);
    }

    @Override
    public String getSuffix() {
        var p = MinecraftClient.getInstance().player;
        return p == null ? null : String.valueOf(AutoTotem.totemCount(p));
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
        movedFrom = null;
        target = -1;
    }
}
