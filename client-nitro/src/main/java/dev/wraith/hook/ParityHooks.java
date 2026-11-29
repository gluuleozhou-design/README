package dev.wraith.hook;

import dev.wraith.WraithClient;
import dev.wraith.combat.Combat;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Keys;
import dev.wraith.module.impl.client.WraithTag;
import dev.wraith.module.impl.render.Freelook;
import dev.wraith.util.Compat;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.scoreboard.Team;
import net.minecraft.text.Text;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The four mixin hooks the Reflect Edition used to leave out, done without mixins, so this
 * edition behaves exactly like the mixin one:
 * <ul>
 *   <li><b>Movement packets</b> ({@code ClientPlayerEntityMixin}): the sprint state the server was
 *       told, and a fresh click/switch window after every movement packet.</li>
 *   <li><b>Keybind changes</b> ({@code KeyBindingMixin}, {@code GameOptionsMixin.write}): noticed
 *       the same tick, not on the next 1 s poll.</li>
 *   <li><b>Tab-list mark</b> ({@code PlayerListHudMixin}): the Wraith mark in front of Wraith users.</li>
 *   <li><b>Chunk-memory radius</b> ({@code ClientChunkManagerMixin}): room to keep chunks out to
 *       Freelook's memory radius.</li>
 * </ul>
 */
public final class ParityHooks {
    private ParityHooks() {}

    // ------------------------------------------------------------------ movement packets

    private static ClientPlayerEntity lastPlayer;
    private static int lastAge;

    /**
     * End of the client tick, before any module runs. Vanilla sends the player's movement packets
     * inside the player's own tick (unless it's riding, when it sends the vehicle's instead), and
     * no Wraith code runs between that and here, so this is the same moment the mixin's
     * HEAD/RETURN pair saw: the sprint flag is unchanged since the packet, and the next window
     * starts now.
     */
    public static void afterPlayerTick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (p == null) {
            lastPlayer = null;
            return;
        }
        if (p != lastPlayer) {
            lastPlayer = p;
            lastAge = p.age - 1; // a new player object: count this tick
        }
        if (p.age == lastAge) return; // the player didn't tick (paused, or still loading in)
        lastAge = p.age;
        if (p.hasVehicle()) return;   // riding: no sendMovementPackets this tick
        Compat.moveHook++;
        Combat.beforeMovementPacket(p);
        InvUtil.newTick();
        Combat.newWindow();
    }

    // ------------------------------------------------------------------ keybind changes

    private static final Map<KeyBinding, String> bound = new HashMap<>();

    /** Start of every tick: any binding Wraith uses moved to another key, so re-read them now. */
    public static void watchKeys(MinecraftClient mc) {
        if (mc.options == null) return;
        boolean changed = false;
        for (KeyBinding k : Keys.used(mc.options)) {
            var key = KeyBindingHelper.getBoundKeyOf(k);
            String now = key == null ? "" : key.getTranslationKey();
            String was = bound.put(k, now);
            if (was != null && !was.equals(now)) changed = true;
        }
        if (changed) Keys.markChanged();
    }

    // ------------------------------------------------------------------ tab-list mark

    /** What the server gave each entry as its tab name (null = none), while ours is shown. */
    private static final Map<UUID, Text> serverName = new HashMap<>();
    /** The marked name we set, to tell our own text from a fresh one from the server. */
    private static final Map<UUID, Text> ours = new HashMap<>();
    private static ClientWorld markWorld;

    /**
     * End of every tick: Wraith users get the mark in front of their tab name, exactly what the
     * mixin's rewrite of {@code getPlayerName} showed (the team colours and prefix included); a
     * name the server changes is picked up and re-marked; everyone else is left untouched.
     */
    public static void tabMarks(MinecraftClient mc) {
        if (mc.world != markWorld) {
            serverName.clear();
            ours.clear();
            markWorld = mc.world;
        }
        if (mc.getNetworkHandler() == null) return;
        WraithClient w = WraithClient.get();
        if (w == null || w.modules() == null) return;
        WraithTag tag = w.modules().get(WraithTag.class);
        for (PlayerListEntry e : mc.getNetworkHandler().getPlayerList()) {
            if (e.getProfile() == null) continue;
            UUID id = e.getProfile().getId();
            Text cur = e.getDisplayName();
            Text mine = ours.get(id);
            if (mine != null && cur != mine) { // the server set a new name since: that's the base now
                serverName.put(id, cur);
                ours.remove(id);
                mine = null;
            }
            if (tag.isUser(id)) {
                Text base = mine == null ? cur : serverName.get(id);
                if (mine == null) serverName.put(id, cur);
                Text shown = base != null ? base : Team.decorateName(e.getScoreboardTeam(), Text.literal(e.getProfile().getName()));
                Text marked = WraithTag.tagged(shown);
                if (mine == null || !mine.equals(marked)) {
                    e.setDisplayName(marked);
                    ours.put(id, marked);
                }
            } else if (mine != null) { // no longer marked: give the server's name back
                e.setDisplayName(serverName.remove(id));
                ours.remove(id);
            }
        }
    }

    // ------------------------------------------------------------------ chunk-memory radius

    private static int appliedRadius = -1, appliedServer = -1;
    private static ClientWorld radiusWorld;

    /**
     * Start of every tick: the client's chunk map is at least Freelook's memory radius (vanilla's
     * radius is {@code max(2, view distance) + 3}; the mixin raised the return of that sum). Set
     * through {@code updateLoadDistance}, which rebuilds the map at the new size keeping every
     * chunk that still fits; redone when the server changes the view distance.
     */
    public static void chunkRadius(MinecraftClient mc) {
        ClientWorld world = mc.world;
        if (world == null) {
            radiusWorld = null;
            return;
        }
        int server = Accessors.serverViewDistance(mc.options);
        if (server <= 0) server = mc.options.getViewDistance().getValue();
        int vanilla = Math.max(2, server) + 3;
        int want = Math.max(vanilla, Freelook.memoryRadius());
        if (world != radiusWorld) {
            radiusWorld = world;
            appliedRadius = vanilla; // a fresh map starts at vanilla's size
            appliedServer = server;
        }
        if (server != appliedServer) { // the server resized the map to its new distance
            appliedServer = server;
            appliedRadius = vanilla;
        }
        if (want == appliedRadius) return;
        world.getChunkManager().updateLoadDistance(want - 3);
        appliedRadius = want;
    }
}
