package dev.wraith.combat;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.Entity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.lwjgl.glfw.GLFW;

/**
 * Wraith never builds packets. Every action is a press of one of your own keys: the key (or
 * mouse button) your keybind is set to is pressed and released through Minecraft's own keyboard
 * and mouse handlers, the same place a real key press arrives. Vanilla, and anything else that
 * listens to your input (key-sound mods, input displays), sees a normal key press. Number keys
 * switch slots, attack and use go through vanilla's own click handling (with vanilla's own
 * crosshair), the inventory key opens and closes your inventory, and inside the inventory the
 * swap-hands (offhand) and number keys move the hovered item. Whatever vanilla would send for
 * that press is what gets sent, in the order vanilla sends it.
 * <p>
 * A press is a real click, not an instant flick: the key goes down and stays down for a finger's
 * moment (about 35 to 85 ms) before it comes up again, so keystroke displays and CPS counters
 * (CreamyKeys and the like) show every click Wraith makes, held and released like yours. A key
 * never stays down into a tick where holding it would do more than the click itself (a held
 * attack key over a block would start mining it), and if the same key is pressed again while it's
 * still down, it comes up first, the way a finger lifts before it clicks again.
 */
public final class Input {
    private Input() {}

    private static long inventoryOpening;

    /**
     * Opens your inventory with your inventory key. Any attack/use/number-key press still queued
     * for this tick is dropped first, and no new ones are queued until the inventory is open (a
     * click in the world while the inventory is open is something no player can do).
     */
    public static boolean openInventory() {
        MinecraftClient mc = mc();
        drainGameplay();
        if (!press(mc.options.inventoryKey)) return false;
        inventoryOpening = System.currentTimeMillis();
        return true;
    }

    /** True while an inventory is opening or open: gameplay presses are held back. */
    public static boolean gameplayBlocked() {
        MinecraftClient mc = mc();
        if (mc.currentScreen != null) return true;
        return System.currentTimeMillis() - inventoryOpening < 250;
    }

    /**
     * Start of every tick: between the inventory key being pressed and the inventory opening, any
     * click or number key that sneaked in (yours included) is dropped. Vanilla would handle them
     * right after opening the inventory in the same tick: a click with the inventory open.
     */
    public static void tickDrain() {
        if (mc().currentScreen == null && System.currentTimeMillis() - inventoryOpening < 250) drainGameplay();
    }

    /**
     * Start and end of every tick: with a screen open nothing may be held: no movement, jump,
     * attack or use key (vanilla lets go of all of them when a screen opens). Bots that were
     * holding one (eating, mining a web, walking) are cut off here, so the inventory is never
     * open while you move, swing or use an item.
     */
    public static void screenGuard() {
        MinecraftClient mc = mc();
        if (mc.currentScreen == null) return;
        down.clear(); // clicks still down: vanilla let go of every key when the screen opened
        var o = mc.options;
        for (KeyBinding k : new KeyBinding[]{o.forwardKey, o.backKey, o.leftKey, o.rightKey, o.jumpKey, o.attackKey, o.useKey}) {
            if (k.isPressed()) k.setPressed(false);
        }
        drainGameplay();
    }

    /** Drops queued (not yet handled) attack, use and number-key presses. */
    public static void drainGameplay() {
        var o = mc().options;
        while (o.attackKey.wasPressed()) { }
        while (o.useKey.wasPressed()) { }
        for (int i = 0; i < 9; i++) {
            boolean dropped = false;
            while (o.hotbarKeys[i].wasPressed()) dropped = true;
            if (dropped) InvUtil.onHotbarPressDropped(i); // the switch never happens: undo its early view
        }
    }

    /** Presses queued on {@code kb} that vanilla hasn't handled yet. */
    public static int pending(KeyBinding kb) { return dev.wraith.hook.Accessors.keyTimesPressed(kb); }

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }

    private static InputUtil.Key key(KeyBinding kb) { return Keys.bound(kb); }

    private static boolean synthetic;

    /** Wraith is sending one of its own key presses right now (its own input hooks step aside). */
    public static boolean synthetic() { return synthetic; }

    /**
     * Press and release key {@code k} through Minecraft's own keyboard or mouse handler, exactly
     * where a real press arrives. In game that queues the press on your keybind; with a screen
     * open the screen gets it (the swap-hands or a number key over the hovered slot).
     */
    private static void tap(InputUtil.Key k) {
        send(k, GLFW.GLFW_PRESS);
        send(k, GLFW.GLFW_RELEASE);
    }

    /** One key-down or key-up event for {@code k}, through Minecraft's own keyboard or mouse handler. */
    private static void send(InputUtil.Key k, int action) {
        MinecraftClient mc = mc();
        long window = mc.getWindow().getHandle();
        synthetic = true;
        try {
            switch (k.getCategory()) {
                // The same handlers a real press reaches: Minecraft's own GLFW callbacks, invoked
                // directly (see dev.wraith.hook.InputHook). Our own input wrapper isn't in this path,
                // so the press is handled exactly as the operating system's would be.
                case MOUSE -> dev.wraith.hook.InputHook.sendMouseButton(window, k.getCode(), action, 0);
                case KEYSYM -> dev.wraith.hook.InputHook.sendKey(window, k.getCode(), GLFW.glfwGetKeyScancode(k.getCode()), action, 0);
                case SCANCODE -> dev.wraith.hook.InputHook.sendKey(window, GLFW.GLFW_KEY_UNKNOWN, k.getCode(), action, 0);
            }
        } finally {
            synthetic = false;
        }
    }

    // ---- natural clicks: down for a finger's moment, then up

    private record Down(KeyBinding kb, long at, long until, int frame) {}

    /** Keys Wraith pressed that are still down, and when each comes up. */
    private static final java.util.Map<InputUtil.Key, Down> down = new java.util.HashMap<>();
    /** Keys a bot is holding on purpose ({@link #hold}): a click's release never lets go of those. */
    private static final java.util.Set<KeyBinding> botHeld = new java.util.HashSet<>();
    private static int frames;

    /** How long a click holds its key down: a finger's moment, a little longer for number keys. */
    private static long holdFor(KeyBinding kb) {
        java.util.concurrent.ThreadLocalRandom r = java.util.concurrent.ThreadLocalRandom.current();
        var o = mc().options;
        if (kb == o.attackKey || kb == o.useKey) return 34 + r.nextInt(42);
        return 45 + r.nextInt(45);
    }

    /** Every rendered frame (before anything else): clicks whose moment is over come up. */
    public static void frame() {
        frames++;
        if (down.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (var e : new java.util.ArrayList<>(down.entrySet())) if (now >= e.getValue().until()) lift(e.getKey(), e.getValue());
    }

    /**
     * Start of every tick, before vanilla looks at any key: a click that a frame has already shown
     * comes up now, so vanilla handles it exactly as one press and nothing more. Only a click made
     * in the frame right before this tick stays down through it (so it's seen), and never the
     * attack key with the crosshair on a block (holding it there would start mining).
     */
    public static void tickStart() {
        if (down.isEmpty()) return;
        MinecraftClient mc = mc();
        long now = System.currentTimeMillis();
        boolean onBlock = mc.crosshairTarget != null && mc.crosshairTarget.getType() == HitResult.Type.BLOCK;
        for (var e : new java.util.ArrayList<>(down.entrySet())) {
            Down d = e.getValue();
            boolean attackOnBlock = d.kb() == mc.options.attackKey && onBlock;
            if (now >= d.until() || frames > d.frame() || attackOnBlock || now - d.at() > 120) lift(e.getKey(), d);
        }
    }

    /** Lets a click's key come up (unless your finger or a bot holds it now). */
    private static void lift(InputUtil.Key k, Down d) {
        down.remove(k);
        KeyBinding kb = d.kb();
        MinecraftClient mc = mc();
        if (mc.currentScreen != null || mc.getWindow() == null) return; // a screen opened: vanilla let go of everything already
        if (botHeld.contains(kb) || Keys.held(kb) || !kb.isPressed()) return;
        send(k, GLFW.GLFW_RELEASE);
        if (kb.isPressed()) kb.setPressed(false); // another binding on the same key got the event
    }

    /** Everything Wraith pressed comes up at once (world change, the module that pressed it stopping). */
    public static void liftAll() {
        for (var e : new java.util.ArrayList<>(down.entrySet())) lift(e.getKey(), e.getValue());
        down.clear();
    }

    /** True if a click Wraith made on {@code kb} is still down. */
    public static boolean clickDown(KeyBinding kb) {
        InputUtil.Key k = key(kb);
        return k != null && down.containsKey(k);
    }

    // ---- holding keys: real key-down and key-up events, never a flipped flag

    /** Toggle keys (sneak or sprint set to Toggle) we flipped, and how they stood before. */
    private static final java.util.Map<KeyBinding, Boolean> toggledFrom = new java.util.HashMap<>();

    /** Sneak or sprint set to "Toggle" in vanilla's controls: a press flips it, a release does nothing. */
    private static boolean toggleKey(KeyBinding kb) {
        var o = mc().options;
        if (kb == o.sneakKey) return o.getSneakToggled().getValue();
        if (kb == o.sprintKey) return o.getSprintToggled().getValue();
        return false;
    }

    /**
     * Hold ({@code down}) or let go of your key for {@code kb}, as a real key-down or key-up event
     * through Minecraft's input handlers, exactly what your finger would send (key-sound mods and
     * input displays see it). Nothing is sent when the key already stands that way. For sneak or
     * sprint set to Toggle, a press flips it, like pressing it yourself. With a screen open nothing
     * is held (vanilla lets go of everything there).
     */
    public static void hold(KeyBinding kb, boolean down) {
        MinecraftClient mc = mc();
        if (mc.currentScreen != null || mc.getWindow() == null) return;
        InputUtil.Key k = key(kb);
        if (down) botHeld.add(kb);
        else botHeld.remove(kb);
        if (k != null) Input.down.remove(k); // a click still down on this key: the hold owns it now
        if (kb.isPressed() == down) return;
        if (k == null) return; // unbound: there's no key to press
        if (toggleKey(kb)) {
            toggledFrom.putIfAbsent(kb, kb.isPressed());
            tap(k);
        } else {
            send(k, down ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
            if (down) note(kb); // holding attack or use starts with a click
        }
        if (kb.isPressed() != down && !toggleKey(kb)) {
            // another binding shares this key and vanilla's key table gave it the event: this one is meant
            kb.setPressed(down);
        }
    }

    /**
     * Back to how your fingers have it: held if you're physically holding that key, let go if not.
     * A toggle key we flipped is flipped back to where you left it.
     */
    public static void restore(KeyBinding kb) {
        if (toggleKey(kb)) {
            Boolean was = toggledFrom.remove(kb);
            if (was != null) hold(kb, was);
            return;
        }
        hold(kb, Keys.held(kb));
    }

    /**
     * Press your key for keybind {@code kb} (a real key press through Minecraft's input
     * handlers); vanilla handles it this tick, before the movement packet. Unbound keybinds are
     * never pressed. Whether you're holding that key yourself is left exactly as it was.
     */
    public static boolean press(KeyBinding kb) {
        InputUtil.Key k = key(kb);
        if (k == null) return false;
        MinecraftClient mc = mc();
        int before = pending(kb);
        if (mc.currentScreen != null) {
            tap(k); // a screen acts on the press itself
            return true;
        }
        Down mine = down.remove(k);
        boolean heldByHand = Keys.held(kb) || botHeld.contains(kb);
        // a key can't go down twice: whatever holds it down (your finger, a bot, our last click) lifts first
        if (kb.isPressed()) send(k, GLFW.GLFW_RELEASE);
        send(k, GLFW.GLFW_PRESS);
        if (heldByHand && mine == null) {
            if (!kb.isPressed()) kb.setPressed(true); // still held by you (or the bot) after the click
        } else {
            long now = System.currentTimeMillis();
            down.put(k, new Down(kb, now, now + holdFor(kb), frames));
            if (!kb.isPressed()) kb.setPressed(true); // another binding on the same key got the event: this one is meant
        }
        // Another binding sharing the key gets the press in vanilla's key table: make sure this
        // one, the one meant, has it too.
        if (pending(kb) <= before) dev.wraith.hook.Accessors.setKeyTimesPressed(kb, before + 1);
        return true;
    }

    /**
     * A finger on {@code kb} going down ({@code true}) or up, nothing more: for Auto Clicker,
     * which plays the whole click itself (down, a moment, up, a gap) even while you hold the button.
     */
    public static void finger(KeyBinding kb, boolean goingDown) {
        InputUtil.Key k = key(kb);
        MinecraftClient mc = mc();
        if (k == null || mc.currentScreen != null || mc.getWindow() == null) return;
        down.remove(k);
        if (kb.isPressed() == goingDown) return;
        int before = pending(kb);
        send(k, goingDown ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
        if (kb.isPressed() != goingDown) kb.setPressed(goingDown);
        if (goingDown && pending(kb) <= before) dev.wraith.hook.Accessors.setKeyTimesPressed(kb, before + 1);
        if (goingDown) note(kb);
    }

    /** Your offhand (swap hands) key, in game. */
    public static boolean swapHands() {
        if (gameplayBlocked() || mc().player == null || mc().player.isSpectator()) return false;
        return press(mc().options.swapHandsKey);
    }

    /** Escape, as a real key press (closes the open screen). */
    public static void escape() {
        tap(InputUtil.Type.KEYSYM.createFromCode(GLFW.GLFW_KEY_ESCAPE));
    }

    // ---- your own attack/use press that a feature took over (anchor trigger, Attribute Swap):
    //      it still reaches everything listening to input, but vanilla doesn't act on it.
    private static KeyBinding swallow;
    private static int swallowBefore;
    private static boolean swallowHeld;

    /** Called before your press reaches vanilla's handler: remember how {@code kb} stood. */
    public static void swallowNext(KeyBinding kb) {
        swallow = kb;
        swallowBefore = pending(kb);
        swallowHeld = kb.isPressed();
    }

    /** Called right after vanilla's handler: take back the press it queued (the feature does the work). */
    public static void applySwallow() {
        if (swallow == null) return;
        KeyBinding kb = swallow;
        swallow = null;
        if (dev.wraith.hook.Accessors.keyTimesPressed(kb) > swallowBefore) dev.wraith.hook.Accessors.setKeyTimesPressed(kb, swallowBefore);
        kb.setPressed(swallowHeld);
    }

    /** A swallowed press whose handler returned early (nothing was queued): forget it. */
    public static void clearSwallow() { swallow = null; }

    /** Press your hotbar key for {@code slot} (0-8). */
    public static boolean hotbar(int slot) {
        if (slot < 0 || slot > 8 || gameplayBlocked()) return false;
        if (mc().player != null && mc().player.isSpectator()) return false; // number keys open the spectator menu there
        return press(mc().options.hotbarKeys[slot]);
    }

    /** True if vanilla's crosshair is on {@code e}: an attack click will hit exactly that. */
    public static boolean aimingAt(Entity e) {
        HitResult hr = mc().crosshairTarget;
        return hr instanceof EntityHitResult ehr && hr.getType() == HitResult.Type.ENTITY && ehr.getEntity() == e;
    }

    /** True if vanilla's crosshair is on {@code pos} ({@code side} too, if given). */
    public static boolean aimingAt(BlockPos pos, Direction side) {
        HitResult hr = mc().crosshairTarget;
        return hr instanceof BlockHitResult bhr && hr.getType() == HitResult.Type.BLOCK && bhr.getBlockPos().equals(pos)
                && (side == null || bhr.getSide() == side);
    }

    // ---- what one finger on one button can do: presses of the same button at least MIN_GAP_MS
    //      apart (a fast double click or butterfly click), and never more than MAX_PER_SECOND in
    //      any second. Your own clicks count too, so Wraith never stacks a click on top of yours.
    private static final long MIN_GAP_MS = 30;
    private static final int MAX_PER_SECOND = 20;
    private static final long[] useTimes = new long[MAX_PER_SECOND], attackTimes = new long[MAX_PER_SECOND];
    private static int useIdx, attackIdx;

    private static boolean paceOk(long[] ring, int idx) {
        long now = System.currentTimeMillis();
        long last = ring[(idx + ring.length - 1) % ring.length], oldest = ring[idx];
        return now - last >= MIN_GAP_MS && now - oldest >= 1000L;
    }

    private static void note(KeyBinding kb) {
        var o = mc().options;
        long now = System.currentTimeMillis();
        if (kb == o.useKey) {
            useTimes[useIdx] = now;
            useIdx = (useIdx + 1) % useTimes.length;
        } else if (kb == o.attackKey) {
            attackTimes[attackIdx] = now;
            attackIdx = (attackIdx + 1) % attackTimes.length;
        }
    }

    /** Whether another press of {@code kb} (attack or use) fits a finger's pace right now. */
    public static boolean paceAllows(KeyBinding kb) {
        var o = mc().options;
        if (kb == o.attackKey) return paceOk(attackTimes, attackIdx);
        if (kb == o.useKey) return paceOk(useTimes, useIdx);
        return true;
    }

    /** One of your own attack or use clicks went through to vanilla (counts towards the pace). */
    public static void notePhysical(KeyBinding kb) { note(kb); }

    /** Left click (attack). Only queued when the crosshair is on {@code target}. */
    public static boolean attack(Entity target) {
        if (gameplayBlocked() || !attackAccepted()) return false;
        if (target != null && !aimingAt(target)) return false;
        if (!press(mc().options.attackKey)) return false;
        note(mc().options.attackKey);
        return true;
    }

    /**
     * Would vanilla act on an attack press this tick? It throws presses away while its own attack
     * cooldown runs (a tick after any screen closes, 10 ticks after a swing at nothing) and while
     * you're using an item. Pressing then would be a click that never happens while the module
     * thinks its hit or break went out.
     */
    public static boolean attackAccepted() {
        MinecraftClient mc = mc();
        if (mc.player == null || mc.player.isUsingItem()) return false;
        if (!paceOk(attackTimes, attackIdx)) return false; // faster than a finger can click
        return dev.wraith.hook.Accessors.attackCooldown(mc) <= 0;
    }

    /**
     * Right click (use) as a fresh press. Not while an item is in use or a block is being mined:
     * vanilla drops the press then.
     */
    public static boolean use() {
        if (!useAccepted() || !press(mc().options.useKey)) return false;
        note(mc().options.useKey);
        return true;
    }

    /** Would vanilla act on a use press this tick? */
    public static boolean useAccepted() {
        MinecraftClient mc = mc();
        if (gameplayBlocked() || mc.player == null || mc.player.isUsingItem()) return false;
        if (!paceOk(useTimes, useIdx)) return false; // faster than a finger can click
        return mc.interactionManager == null || !mc.interactionManager.isBreakingBlock();
    }

    /**
     * Press your key for {@code kb} with a screen open (a real key press, which the screen gets:
     * the inventory key closes it, the offhand and number keys move the hovered item).
     */
    public static boolean inScreen(KeyBinding kb) {
        Screen s = mc().currentScreen;
        InputUtil.Key k = key(kb);
        if (s == null || k == null) return false;
        tap(k);
        return true;
    }
}
