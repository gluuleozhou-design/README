package dev.wraith.module.impl.client;

import dev.wraith.WraithClient;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerModelPart;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lets Wraith users spot each other: the Wraith mark appears next to their name in the tab
 * list.
 * <p>
 * Minecraft gives clients no way to talk to each other directly, so it uses something every
 * player can already see: your skin layers. Every 15 seconds your left trouser layer flicks for
 * exactly one second (through the normal skin settings, like changing it in the menu), and other
 * Wraith clients that see that rhythm twice mark you. <b>Off by default, and keep in mind:</b>
 * a server, or anyone else who learns the rhythm, can notice it too.
 */
public final class WraithTag extends Module {
    private static final PlayerModelPart PART = PlayerModelPart.LEFT_PANTS_LEG;
    private static final int PERIOD = 300, PULSE = 20;          // ticks
    private static final Identifier FONT = Identifier.of("wraith", "logo");

    public final BooleanSetting showMe = add(new BooleanSetting("Show me to others", "Send the rhythm so other Wraith users see your mark", true));
    public final BooleanSetting showThem = add(new BooleanSetting("Show other users", "Put the mark next to Wraith users in the tab list", true));

    private final Set<UUID> users = new HashSet<>();
    private final Map<UUID, Seen> seen = new HashMap<>();
    private int clock, pulseLeft;
    private boolean original;

    private static final class Seen {
        boolean lastState;
        int changedAt = -1, pulses, lastPulseAt = -10000;
    }

    public WraithTag() {
        super("Wraith Tag", "See other Wraith users in the tab list (they can see you too)", Category.CLIENT);
        icon(Icon.LOGO);
    }

    /**
     * The mark: one small glyph in Wraith's logo font, tinted with your accent colour (on your
     * screen only). Its own text node, so nothing appended next to it inherits the logo font.
     */
    public static MutableText mark() {
        int accent = dev.wraith.render.LotusRenderer.petalColor(WraithClient.get().themes().get()) & 0xFFFFFF;
        return Text.literal("\ue000").setStyle(Style.EMPTY.withFont(FONT).withColor(accent));
    }

    /** {@code name} with the mark in front: siblings of an empty root, so the name keeps its own style. */
    public static Text tagged(Text name) {
        return Text.empty().append(mark()).append(Text.literal(" ")).append(name);
    }

    public boolean isUser(UUID id) {
        if (!isEnabled() || !showThem.get()) return false;
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        return users.contains(id) || (p != null && p.getUuid().equals(id) && showMe.get());
    }

    @Override
    protected void onDisable() { endPulse(); }

    private void endPulse() {
        if (pulseLeft <= 0) return;
        pulseLeft = 0;
        var o = MinecraftClient.getInstance().options;
        o.setPlayerModelPart(PART, original);
        o.sendClientSettings();
    }

    @Override
    protected void onTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity me = mc.player;
        if (me == null || mc.world == null) return;
        clock++;

        // send: flip the layer for one second every fifteen
        if (pulseLeft > 0 && --pulseLeft == 0) {
            mc.options.setPlayerModelPart(PART, original);
            mc.options.sendClientSettings();
        } else if (showMe.get() && pulseLeft == 0 && clock % PERIOD == 0) {
            original = mc.options.isPlayerModelPartEnabled(PART);
            mc.options.setPlayerModelPart(PART, !original);
            mc.options.sendClientSettings();
            pulseLeft = PULSE;
        }

        // listen: a one-second flip, twice, fifteen seconds apart
        if (!showThem.get()) return;
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == me) continue;
            Seen s = seen.computeIfAbsent(p.getUuid(), k -> new Seen());
            boolean state = p.isPartVisible(PART);
            if (s.changedAt < 0) {
                s.lastState = state;
                s.changedAt = clock;
                continue;
            }
            if (state == s.lastState) continue;
            int held = clock - s.changedAt;
            if (held >= PULSE - 3 && held <= PULSE + 3) {             // it flipped back after about a second
                int gap = clock - s.lastPulseAt;
                s.pulses = gap >= PERIOD - 30 && gap <= PERIOD + 30 ? s.pulses + 1 : 1;
                s.lastPulseAt = clock;
                if (s.pulses >= 2 && users.add(p.getUuid())) {
                    WraithClient.get().notifications().info("Wraith Tag", p.getName().getString() + " is using Wraith");
                }
            }
            s.lastState = state;
            s.changedAt = clock;
        }
    }

    @Override
    public void onWorldChange() {
        seen.clear();
        pulseLeft = 0;
    }
}
