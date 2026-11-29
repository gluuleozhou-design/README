package dev.wraith.module.impl.render;

import dev.wraith.WraithClient;
import dev.wraith.bases.BaseMath;
import dev.wraith.bases.BaseMath.Dim;
import dev.wraith.bases.BaseMath.Facts;
import dev.wraith.bases.BaseMath.Kind;
import dev.wraith.bases.BaseMath.Spot;
import dev.wraith.bases.BaseMath.Type;
import dev.wraith.bases.BaseMath.Verdict;
import dev.wraith.bases.BaseScanner;
import dev.wraith.combat.Keys;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.render.WorldBoxes;
import dev.wraith.render.WorldLabels;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import dev.wraith.util.ChunkScan;
import dev.wraith.util.Log;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.render.Camera;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.decoration.LeashKnotEntity;
import net.minecraft.entity.decoration.painting.PaintingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.entity.vehicle.AbstractMinecartEntity;
import net.minecraft.entity.vehicle.ChestMinecartEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Finds player bases, stashes, regears and placed spawners in every chunk the server sends you,
 * tells you what each one is, how sure it is and how likely it's still untouched, remembers them
 * per server, and has Freelook go and look at each new one so you can check it yourself.
 * <p>
 * <b>Scanning.</b> Every chunk is read from the bottom of the world (y -64) to the top the moment
 * it arrives and again whenever something in it changes: a quick palette check per 16-block
 * section on the game thread, the block-by-block work on a background thread (see
 * {@link BaseScanner}, which also sees through anti-xray's fake chests). Chunks you've left stay in
 * its memory (saved to {@code wraith/basefinder/<server>/<dimension>.txt}), so the area it covers
 * is everywhere you've been, not just your render distance.
 * <p>
 * <b>Judging.</b> See {@link BaseMath}: every block kind knows where nature makes it (from
 * Mojang's own structure files), blocks are grouped by how close they are (a base's rooms come out
 * as one find, litter scattered around stays as many weak bits), and each group is scored. Storage
 * and valuables count most, well underground counts for a lot, things near the open sky count
 * against (everyone leaves stuff up there), and a chest or two with a crafting table is a stop on the
 * way, not a base. Nothing is ever shown above 99%: from outside, nothing is certain.
 * <p>
 * <b>Checking.</b> Each new find is captured: when you're standing still and nobody's around,
 * Freelook's camera goes to it for a moment, takes a screenshot from the best open spot inside
 * and comes straight back (saved to {@code wraith/basefinder/captures}, with a link in chat). In
 * Freelook, left and right click go through the finds; sneak-click marks one as not a base (hidden
 * from then on) or confirms it.
 * <p>
 * It only reads what the server sends you; nothing is sent.
 */
public final class BaseFinder extends Module {
    public final NumberSetting confidence = add(new NumberSetting("Confidence needed",
            "How sure it must be that a spot is really someone's base before it's shown. Scores stop at 99%: from outside, nothing is certain", 85, 50, 99, 1).suffix("%"));
    public final BooleanSetting stashes = add(new BooleanSetting("Stashes", "Piles of storage: shulker boxes, double chests, barrels", true));
    public final BooleanSetting regears = add(new BooleanSetting("Regears", "A few shulker boxes of gear, often by an ender chest", true));
    public final BooleanSetting bases = add(new BooleanSetting("Bases", "Where someone lives: storage with furniture, farms and builds around it", true));
    public final BooleanSetting spawnerBases = add(new BooleanSetting("Spawner bases",
            "Spawners a player placed: a mob no dungeon has, several together, a stack count over them, or nothing of a dungeon around", true));
    public final BooleanSetting valuables = add(new BooleanSetting("Valuable blocks", "Netherite, diamond and emerald blocks, beacons, dragon eggs, conduits", true));
    public final BooleanSetting tradingHalls = add(new BooleanSetting("Trading halls", "Villagers kept far from any village", true));
    public final BooleanSetting farms = add(new BooleanSetting("Farms", "Big farms and redstone builds", true));
    public final BooleanSetting hideouts = add(new BooleanSetting("Small hideouts", "A few chests and furniture well underground: someone's camp, not much in it", false));
    public final BooleanSetting portals = add(new BooleanSetting("Portals", "Portals with little else around", false));
    public final BooleanSetting naturalSpawners = add(new BooleanSetting("Natural spawners", "Dungeon, mineshaft, fortress spawners: not bases, but where people go", false));
    public final BooleanSetting timeClues = add(new BooleanSetting("Amethyst & kelp clues",
            "Geodes and kelp grown far past how they generate: only happens with a player within 128 blocks for a long time (shows about how long)", true));
    public final BooleanSetting traces = add(new BooleanSetting("Weak traces", "Also show finds below the confidence needed", false));
    public final ModeSetting raided = add(new ModeSetting("Raided bases",
            "Bases that look raided: only blast-proof blocks left (ender chests, enchanting tables, anvils), scattered rubble, the storage gone, TNT or loot lying about, fire, a gloating sign. Hide: not shown. Show: shown, marked raided",
            "Hide", "Hide", "Show"));
    public final ModeSetting surfaceFinds = add(new ModeSetting("Surface finds",
            "Finds near the open sky. Everyone leaves things lying around up there; bases are mostly hidden underground. Big ones only: 16+ storage, valuables or placed spawners",
            "Big ones only", "Big ones only", "All", "None"));
    public final NumberSetting spawnRange = add(new NumberSetting("Ignore near spawn",
            "Nothing within this many blocks of the world's spawn (it's all players' leftovers there). 0 shows everything", 500, 0, 10000, 100).suffix(" blocks"));
    public final BooleanSetting capture = add(new BooleanSetting("Freelook capture",
            "When something new is found and you're standing still with nobody around, Freelook's camera goes to it for a moment, takes a screenshot so you can check it's really a base, and comes straight back. Saved to wraith/basefinder/captures (link in chat)", true));
    public final BooleanSetting notify = add(new BooleanSetting("Notify", "A notification for each new find, with what and where", true));
    public final BooleanSetting remember = add(new BooleanSetting("Remember", "Keep finds (and chunks you've passed) per server and dimension, across sessions", true));
    public final BooleanSetting forget = add(new BooleanSetting("Forget this world", "Switch on to wipe what it remembers for this server and dimension", false));
    public final BooleanSetting saveFile = add(new BooleanSetting("Log to file", "Also write each new find to wraith/bases.txt", true));
    public final BooleanSetting boxes = add(new BooleanSetting("Boxes", "A box around each find, through walls", true));
    public final NumberSetting boxFill = nitro(new NumberSetting("Box fill", "A see-through fill in each find's box and its highlighted blocks (0 = outlines only)", 8, 0, 40, 2).suffix("%"));
    public final BooleanSetting fadeFar = nitro(new BooleanSetting("Fade far finds", "Finds far away are drawn fainter, so the near ones stand out", true));
    public final BooleanSetting labels = add(new BooleanSetting("Labels", "What each find is, how sure, the ungriefed chance, why, coordinates", true));
    public final NumberSetting labelRange = add(new NumberSetting("Label range", "How far away labels show", 1024, 64, 30000, 64).suffix(" m"));
    public final BooleanSetting tracers = add(new BooleanSetting("Tracers", "A line from your crosshair to each find", false));
    public final BooleanSetting highlight = add(new BooleanSetting("Highlight blocks", "Outline the blocks that gave it away (within 64 blocks)", true));
    public final ModeSetting colours = add(new ModeSetting("Colours", "By type: stash gold, regear cyan, base green, spawners red... Theme: your theme's accent", "By type", "By type", "Theme"));
    public final NumberSetting speed = add(new NumberSetting("Scan budget", "Game-thread time per tick for reading chunks (the heavy part runs in the background)", 3, 1, 10, 1).suffix(" ms"));

    /** Marks kept on finds (see {@link Spot#flags}). */
    public static final int ANNOUNCED = 1, DISMISSED = 2, CONFIRMED = 4, CAPTURED = 8;

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Wraith captures");
        t.setDaemon(true);
        return t;
    });

    private final ChunkScan<Boolean> scan = new ChunkScan<>(this::submit);
    private final Map<Long, Facts> blockFacts = new HashMap<>(), entityFacts = new HashMap<>();
    private final Marks announced = new Marks(), dismissed = new Marks(), confirmed = new Marks(), captured = new Marks();
    private final Map<Long, Integer> captureTries = new HashMap<>();
    private volatile List<Spot> judged = List.of();
    private volatile boolean judging;
    private List<Spot> shown = List.of();
    private volatile String place = "";
    private Dim dim = Dim.OVERWORLD;
    private BlockPos spawn;
    private boolean factsDirty, memoryDirty, marksDirty;
    private int clock, idleTicks, nextJudgeAt, nextCaptureAt;
    private float lastYaw, lastPitch;

    public BaseFinder() {
        super("Base Finder", "Finds bases, stashes, regears and placed spawners in every chunk you load, and captures each one so you can check it", Category.RENDER);
        icon(Icon.HOUSE);
    }

    @Override
    protected void onEnable() {
        BaseScanner.ensureTable();
        BaseScanner.listen(true);
        scan.clear();
        place = "";
    }

    @Override
    protected void onDisable() {
        Freelook.abortCapture();
        save();
        BaseScanner.listen(false);
        scan.clear();
        blockFacts.clear();
        entityFacts.clear();
        clearMarks();
        judged = List.of();
        shown = List.of();
        place = "";
    }

    @Override
    public void onWorldChange() {
        Freelook.abortCapture();
        save();
        BaseScanner.reset();
        scan.clear();
        place = "";
    }

    /** A block Base Finder counts (for Freelook's X-ray). */
    public static boolean isBaseBlock(Block b) { return BaseScanner.isTrace(b); }

    private Boolean submit(net.minecraft.world.chunk.WorldChunk chunk) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world != null) BaseScanner.submit(chunk, mc.world);
        return Boolean.TRUE;
    }

    // ------------------------------------------------------------------ ticking

    @Override
    protected void onTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return;
        String here = placeKey(mc);
        if (!here.equals(place)) enter(mc, here);
        if (forget.get()) {
            forget.set(false);
            wipe();
        }
        spawn = mc.world.getSpawnPos();
        int radius = Math.max(mc.options.getClampedViewDistance() + 1, Freelook.memoryRadius());
        scan.tick(radius, speed.getInt() * 1_000_000L, 2400);
        for (Facts f : BaseScanner.drain()) {
            long k = BaseMath.key(f.cx, f.cz);
            if (f.worthKeeping(dim)) blockFacts.put(k, f);
            else if (blockFacts.remove(k) == null) continue;
            factsDirty = true;
            memoryDirty = true;
        }
        clock++;
        if (clock % 20 == 0) entities(mc, p);
        if (clock % 200 == 0) BaseScanner.prune(mc.world);
        if (factsDirty && !judging && clock >= nextJudgeAt) judge();
        List<Spot> fresh = judged;
        if (fresh != shown || marksDirty) {
            marksDirty = false;
            for (Spot s : fresh) s.flags = marksOf(s);
            shown = fresh;
            announce(mc);
        }
        idle(mc, p);
        captureStep(mc, p);
        if (clock % 600 == 0 && memoryDirty) save();
    }

    /** Groups and judges everything known in this dimension, in the background. */
    private void judge() {
        factsDirty = false;
        judging = true;
        nextJudgeAt = clock + 30;
        Map<Long, Facts> blocks = new HashMap<>(blockFacts), entities = new HashMap<>(entityFacts);
        Dim d = dim;
        String forPlace = place;
        BaseScanner.background(() -> {
            try {
                List<Spot> out = BaseMath.spots(blocks, entities, d);
                if (forPlace.equals(place)) judged = out; // not if you've changed world meanwhile
            } catch (Throwable t) {
                Log.warn("Base Finder couldn't judge: " + t);
            } finally {
                judging = false;
            }
        });
    }

    /** Entities give a lot away too: item frames, armor stands, pets, villagers far underground, other players, stack counts over spawners. */
    private void entities(MinecraftClient mc, ClientPlayerEntity self) {
        ClientWorld w = mc.world;
        Map<Long, Facts> seen = new HashMap<>();
        for (Entity e : w.getEntities()) {
            if (e == self) continue;
            int x = e.getBlockX(), y = e.getBlockY(), z = e.getBlockZ();
            long key = BaseMath.key(x >> 4, z >> 4);
            if (e instanceof PlayerEntity other) {
                Facts f = seen.computeIfAbsent(key, kk -> new Facts(x >> 4, z >> 4));
                if (f.players.size() < 12) f.players.add(BaseMath.clean(other.getName().getString()));
                continue;
            }
            String holo = hologram(e);
            if (holo != null) {
                Facts f = seen.computeIfAbsent(key, kk -> new Facts(x >> 4, z >> 4));
                if (f.holograms.size() < 16) f.holograms.add(BaseMath.clean(holo) + "@" + x + "," + y + "," + z);
                continue;
            }
            Kind k = null;
            String note = null;
            if (e instanceof ItemFrameEntity frame) {
                ItemStack held = frame.getHeldItemStack();
                k = held.isEmpty() ? Kind.FRAME_EMPTY : Kind.FRAME_FILLED;
                if (!held.isEmpty()) note = held.getName().getString();
            } else if (e instanceof ArmorStandEntity stand) {
                if (stand.isInvisible() || stand.isMarker()) continue; // a server's helper, not furniture
                k = Kind.ARMOR_STAND;
                for (ItemStack s : stand.getArmorItems()) if (!s.isEmpty()) note = "armor stand with " + s.getName().getString();
            } else if (e instanceof PaintingEntity) k = Kind.PAINTING;
            else if (e instanceof AbstractMinecartEntity && !(e instanceof ChestMinecartEntity)) k = Kind.MINECART;
            else if (e instanceof AbstractBoatEntity) k = Kind.BOAT;
            else if (e instanceof EndCrystalEntity) k = Kind.END_CRYSTAL;
            else if (e instanceof VillagerEntity) k = Kind.VILLAGER;
            else if (e instanceof TameableEntity t && t.isTamed()) k = Kind.TAMED;
            else if (e instanceof AbstractHorseEntity h && h.isTame()) k = Kind.TAMED;
            else if (e instanceof MobEntity && e.hasCustomName()) k = Kind.NAMED;
            else if (e instanceof LeashKnotEntity) k = Kind.LEASH;
            else if (e instanceof ItemEntity && e.getY() < 0) k = Kind.ITEM_DEEP;
            if (k == null) continue;
            Facts f = seen.computeIfAbsent(key, kk -> new Facts(x >> 4, z >> 4));
            f.add(k, x, y, z, depthAt(w, x, y, z));
            if (note != null && f.frameItems.size() < 24) f.frameItems.add(BaseMath.clean(note));
        }
        // chunks close to you are fully in sight: what's not there any more is gone; further out only add
        int pcx = self.getBlockX() >> 4, pcz = self.getBlockZ() >> 4;
        boolean changed = false;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                long k = BaseMath.key(pcx + dx, pcz + dz);
                if (!seen.containsKey(k) && entityFacts.remove(k) != null) changed = true;
            }
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<Long, Facts> e : seen.entrySet()) {
            Facts old = entityFacts.get(e.getKey());
            Facts fresh = e.getValue();
            fresh.scannedAt = now;
            // out there entities come and go from sight: keep the fuller sighting
            if (old != null && (Math.abs(old.cx - pcx) > 2 || Math.abs(old.cz - pcz) > 2) && fresh.nPoints < old.nPoints) continue;
            if (same(old, fresh)) continue;
            entityFacts.put(e.getKey(), fresh);
            changed = true;
        }
        if (changed) {
            factsDirty = true;
            memoryDirty = true;
        }
    }

    /** Floating text: a text display, or an invisible armor stand showing its name (a plugin's stack count, a shop sign...). */
    private static String hologram(Entity e) {
        Text t = null;
        if (e instanceof DisplayEntity.TextDisplayEntity td) t = td.getText();
        else if (e instanceof ArmorStandEntity a && (a.isInvisible() || a.isMarker()) && a.hasCustomName() && a.isCustomNameVisible()) t = a.getCustomName();
        if (t == null) return null;
        String s = t.getString().trim();
        return s.isEmpty() ? null : s;
    }

    /** How far under the surface (y) is at (x, z): the highest of a few columns around, as the scanner works it out. */
    private static int depthAt(ClientWorld w, int x, int y, int z) {
        int top = Integer.MIN_VALUE;
        for (int dx = -2; dx <= 2; dx += 2) for (int dz = -2; dz <= 2; dz += 2) top = Math.max(top, w.getTopY(Heightmap.Type.WORLD_SURFACE, x + dx, z + dz));
        return Math.max(0, Math.min(63, top - 1 - y));
    }

    private static boolean same(Facts a, Facts b) {
        if (a == null) return false;
        for (int band = 0; band < BaseMath.BANDS; band++) if (!java.util.Arrays.equals(a.counts[band], b.counts[band])) return false;
        return a.players.equals(b.players) && a.frameItems.equals(b.frameItems) && a.holograms.equals(b.holograms);
    }

    // ------------------------------------------------------------------ what's shown

    /** Whether a judged spot is shown with the current settings. */
    public boolean shows(Spot s) {
        if ((s.flags & DISMISSED) != 0 || nearSpawn(s)) return false;
        Verdict v = s.verdict;
        if (v.type == Type.ACTIVITY) return timeClues.get();
        if (v.type == Type.NATURAL_SPAWNER) return naturalSpawners.get();
        if ((s.flags & CONFIRMED) != 0) return true; // you looked and said it is
        if (v.raided && raided.is("Hide")) return false;
        if (v.surface && !surfaceAllowed(v)) return false;
        if (v.confidence < confidence.get() / 100.0) return traces.get() && v.confidence >= 0.25 && (v.type == Type.TRACES || typeOn(v.type));
        return typeOn(v.type);
    }

    private boolean typeOn(Type t) {
        return switch (t) {
            case STASH -> stashes.get();
            case REGEAR -> regears.get();
            case SPAWNERS -> spawnerBases.get();
            case BASE -> bases.get();
            case TRADING_HALL -> tradingHalls.get();
            case VALUABLES -> valuables.get();
            case FARM -> farms.get();
            case PORTAL -> portals.get();
            case CAMP -> hideouts.get();
            case NATURAL_SPAWNER -> naturalSpawners.get();
            case ACTIVITY -> timeClues.get();
            case TRACES -> traces.get();
        };
    }

    /** A find near the open sky only shows if it's big (or Surface finds says otherwise). */
    private boolean surfaceAllowed(Verdict v) {
        if (surfaceFinds.is("All")) return true;
        if (surfaceFinds.is("None")) return false;
        return v.storage >= 16 || v.valuables >= 12 || v.placedSpawners >= 2 || v.villagers >= 8;
    }

    private boolean nearSpawn(Spot s) {
        int r = spawnRange.getInt();
        if (r <= 0 || spawn == null) return false;
        double sx = spawn.getX(), sz = spawn.getZ();
        if (dim == Dim.NETHER) {
            sx /= 8;
            sz /= 8;
            r /= 8;
        } else if (dim != Dim.OVERWORLD) return false;
        double dx = s.centerX - sx, dz = s.centerZ - sz;
        return dx * dx + dz * dz < (double) r * r;
    }

    /** The finds shown now, nearest first. */
    public List<Spot> finds() {
        MinecraftClient mc = MinecraftClient.getInstance();
        List<Spot> out = new ArrayList<>();
        for (Spot s : shown) if (shows(s)) out.add(s);
        if (mc.player != null) {
            Vec3d p = mc.player.getPos();
            out.sort((a, b) -> Double.compare(dist2(a, p), dist2(b, p)));
        }
        return out;
    }

    private static double dist2(Spot s, Vec3d p) {
        double dx = s.centerX + 0.5 - p.x, dz = s.centerZ + 0.5 - p.z;
        return dx * dx + dz * dz;
    }

    public int colour(Type t) {
        if (colours.is("Theme")) return dev.wraith.theme.Ui.theme().accent;
        return switch (t) {
            case STASH -> 0xFFFFC94A;
            case REGEAR -> 0xFF4FE3F0;
            case SPAWNERS -> 0xFFFF5A5A;
            case BASE -> 0xFF62E87A;
            case TRADING_HALL -> 0xFFFF9F43;
            case VALUABLES -> 0xFFE07BFF;
            case FARM -> 0xFFB6F25A;
            case PORTAL -> 0xFFB46CFF;
            case CAMP -> 0xFF7FD6B0;
            case NATURAL_SPAWNER -> 0xFFB07070;
            case ACTIVITY -> 0xFFC48BFF;
            case TRACES -> 0xFF9AA3B5;
        };
    }

    private static int pct(double p) { return (int) Math.min(99, Math.round(p * 100)); }

    /** "Stash · 96% · ungriefed 80%" */
    public static String title(Verdict v) {
        if (v.type == Type.ACTIVITY) return "Long-loaded area";
        if (v.type == Type.NATURAL_SPAWNER) return "Natural spawner";
        return v.type.label + " · " + pct(v.confidence) + "% · " + (v.raided ? "raided" : "ungriefed " + pct(v.ungriefed) + "%");
    }

    /** The title, and whether you confirmed it. */
    public static String title(Spot s) { return title(s.verdict) + ((s.flags & CONFIRMED) != 0 ? " · confirmed" : ""); }

    /** The lines under the title: why it was flagged, what stands out. */
    public static List<String> details(Spot s) {
        Verdict v = s.verdict;
        List<String> out = new ArrayList<>();
        List<String> time = new ArrayList<>();
        if (v.amethystHours >= 0) time.add("amethyst grown " + BaseMath.hours(v.amethystHours));
        if (v.kelpHours >= 0) time.add("kelp grown " + BaseMath.hours(v.kelpHours));
        if (v.beesBusy) time.add("bee nests full");
        if (v.type == Type.ACTIVITY) {
            out.add("Someone spent time within 128 blocks: " + String.join(", ", time));
            return out;
        }
        out.addAll(v.reasons);
        if (v.type == Type.NATURAL_SPAWNER) return out;
        if (!v.spawnerMobs.isEmpty()) {
            StringBuilder sb = new StringBuilder("Spawners: ");
            int i = 0;
            for (Map.Entry<String, Integer> e : v.spawnerMobs.entrySet()) {
                if (i++ > 0) sb.append(", ");
                sb.append(e.getKey()).append(e.getValue() > 1 ? " x" + e.getValue() : "");
            }
            out.add(sb.toString());
        }
        for (String r : v.rare) if (!r.isEmpty() && !Character.isDigit(r.charAt(0))) out.add(Character.toUpperCase(r.charAt(0)) + r.substring(1));
        if (!time.isEmpty()) out.add("Someone spent time within 128 blocks: " + String.join(", ", time));
        if (v.n(Kind.HIDDEN_STORAGE) > 0) out.add(v.n(Kind.HIDDEN_STORAGE) + " storage hidden by anti-xray");
        if (!s.frameItems.isEmpty()) out.add("Frames: " + String.join(", ", s.frameItems.subList(0, Math.min(4, s.frameItems.size()))));
        if (!s.heads.isEmpty()) out.add("Heads: " + String.join(", ", s.heads.subList(0, Math.min(3, s.heads.size()))));
        if (!s.signs.isEmpty()) out.add("Sign: \"" + s.signs.get(0) + "\"");
        if (!s.holograms.isEmpty()) out.add("Floating text: \"" + s.holograms.get(0) + "\"");
        if (!v.griefSigns.isEmpty()) out.add("Grief signs: " + String.join(", ", v.griefSigns));
        if (!s.players.isEmpty()) out.add("Seen here: " + String.join(", ", s.players.subList(0, Math.min(3, s.players.size()))));
        return out;
    }

    /** Whether something there changed within the last minute while you're far away: someone's around. */
    public static boolean activeNow(Spot s, Vec3d you) {
        double dx = s.centerX - you.x, dz = s.centerZ - you.z;
        if (dx * dx + dz * dz < 160 * 160) return false; // your own simulation distance may tick it
        int n = 0;
        for (long k : s.chunks) n += BaseScanner.recentUpdates(k);
        return n >= 3;
    }

    private void announce(MinecraftClient mc) {
        double need = confidence.get() / 100.0;
        for (Spot s : shown) {
            if ((s.flags & ANNOUNCED) != 0 || !shows(s)) continue;
            Verdict v = s.verdict;
            if (v.type == Type.NATURAL_SPAWNER || v.type == Type.TRACES) continue;
            if (v.type != Type.ACTIVITY && v.confidence < need) continue;
            announced.add(s.anchorX, s.anchorY, s.anchorZ);
            s.flags |= ANNOUNCED;
            memoryDirty = true;
            String where = "X " + s.centerX + "  Y " + s.centerY + "  Z " + s.centerZ;
            List<String> det = details(s);
            String what = det.isEmpty() ? "" : det.get(0);
            if (notify.get()) WraithClient.get().notifications().success(title(s), where + (what.isEmpty() ? "" : ": " + what));
            if (saveFile.get()) log(mc, where, s);
        }
    }

    private void log(MinecraftClient mc, String where, Spot s) {
        try {
            String line = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + " | " + serverName(mc) + " | "
                    + mc.world.getRegistryKey().getValue() + " | " + where + " | " + title(s) + " | " + String.join("; ", details(s)) + System.lineSeparator();
            Path dir = FabricLoader.getInstance().getGameDir().resolve("wraith");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("bases.txt"), line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) {
            Log.warn("Base Finder couldn't write bases.txt: " + e.getMessage());
        }
    }

    public void collectBoxes(Camera cam) {
        if (!isEnabled() || shown.isEmpty() || cam == null) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;
        Vec3d eye = cam.getPos();
        Vec3d start = eye.add(Vec3d.fromPolar(cam.getPitch(), cam.getYaw()).multiply(0.6));
        double range = labelRange.get();
        for (Spot s : shown) {
            if (!shows(s)) continue;
            Verdict v = s.verdict;
            int c = colour(v.type);
            double x1, y1, z1, x2, y2, z2;
            if (v.type == Type.ACTIVITY) {
                // the geode or kelp's chunk (someone was within 128 blocks of it)
                long k = s.chunks.get(0);
                x1 = BaseMath.keyX(k) * 16;
                z1 = BaseMath.keyZ(k) * 16;
                x2 = x1 + 16;
                z2 = z1 + 16;
                y1 = s.centerY - 4;
                y2 = s.centerY + 4;
            } else {
                x1 = s.minX - 0.25;
                y1 = s.minY - 0.25;
                z1 = s.minZ - 0.25;
                x2 = s.maxX + 1.25;
                y2 = s.maxY + 1.25;
                z2 = s.maxZ + 1.25;
            }
            double cx = (x1 + x2) / 2, cz = (z1 + z2) / 2;
            double dx = cx - eye.x, dy = y2 - eye.y, dz = cz - eye.z;
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (fadeFar.get()) c = dev.wraith.util.ColorUtil.withAlpha(c, ((c >>> 24) / 255f) * (float) Math.max(0.35, 1.0 - dist / Math.max(256.0, range)));
            if (boxes.get()) WorldBoxes.add(x1, y1, z1, x2, y2, z2, c, boxFill.getFloat() / 100f);
            if (tracers.get() && !Freelook.cameraActive()) WorldBoxes.line(start.x, start.y, start.z, cx, (y1 + y2) / 2, cz, c);
            if (highlight.get() && dist < 64) {
                int dimc = (c & 0x00FFFFFF) | 0xAA000000;
                for (int[] b : s.spots) WorldBoxes.add(b[0] + 0.05, b[1] + 0.05, b[2] + 0.05, b[0] + 0.95, b[1] + 0.95, b[2] + 0.95, dimc, boxFill.getFloat() / 50f);
            }
            if (labels.get() && dist <= range) {
                List<String> lines = new ArrayList<>();
                lines.add(title(s) + (activeNow(s, mc.player.getPos()) ? "  · active now" : ""));
                List<String> det = details(s);
                lines.addAll(det.subList(0, Math.min(4, det.size())));
                lines.add(s.centerX + " " + s.centerY + " " + s.centerZ + "  ·  " + Math.round(Math.sqrt(dist * dist + dy * dy)) + " m");
                WorldLabels.add(cx, y2 + 1.0, cz, c, lines.toArray(new String[0]));
            }
        }
    }

    @Override
    public String getSuffix() {
        int n = 0;
        for (Spot s : shown) if (shows(s) && s.verdict.type != Type.ACTIVITY && s.verdict.type != Type.NATURAL_SPAWNER) n++;
        return Integer.toString(n);
    }

    // ------------------------------------------------------------------ checking finds: marks, captures

    /** You looked and it isn't a base: hidden from now on (here and across sessions). */
    public void dismiss(Spot s) {
        dismissed.add(s.anchorX, s.anchorY, s.anchorZ);
        s.flags |= DISMISSED;
        memoryDirty = true;
        marksDirty = true;
    }

    /** You looked and it is: always shown, marked confirmed. */
    public void confirm(Spot s) {
        confirmed.add(s.anchorX, s.anchorY, s.anchorZ);
        s.flags |= CONFIRMED;
        memoryDirty = true;
        marksDirty = true;
    }

    private int marksOf(Spot s) {
        int pad = s.verdict.type == Type.ACTIVITY ? 12 : 4;
        int f = 0;
        if (announced.any(s, pad)) f |= ANNOUNCED;
        if (dismissed.any(s, pad)) f |= DISMISSED;
        if (confirmed.any(s, pad)) f |= CONFIRMED;
        if (captured.any(s, pad)) f |= CAPTURED;
        return f;
    }

    /** Whether you've been standing still, not looking around, with no screen open and nobody near (for captures). */
    private void idle(MinecraftClient mc, ClientPlayerEntity p) {
        GameOptions o = mc.options;
        boolean busy = mc.currentScreen != null || p.hurtTime > 0 || !p.isOnGround() || p.getVelocity().horizontalLengthSquared() > 4e-4
                || p.isUsingItem() || Keys.held(o.forwardKey) || Keys.held(o.backKey) || Keys.held(o.leftKey) || Keys.held(o.rightKey)
                || Keys.held(o.jumpKey) || Keys.held(o.attackKey) || Keys.held(o.useKey)
                || Math.abs(MathHelper.wrapDegrees(p.getYaw() - lastYaw)) > 1f || Math.abs(p.getPitch() - lastPitch) > 1f;
        if (!busy) {
            for (PlayerEntity other : mc.world.getPlayers()) {
                if (other != p && other.squaredDistanceTo(p) < 48 * 48) {
                    busy = true;
                    break;
                }
            }
        }
        idleTicks = busy || Freelook.cameraActive() ? 0 : idleTicks + 1;
        lastYaw = p.getYaw();
        lastPitch = p.getPitch();
    }

    /** When it's safe, has Freelook take a look at the nearest find that hasn't been captured yet. */
    private void captureStep(MinecraftClient mc, ClientPlayerEntity p) {
        Freelook.captureTick();
        if (!capture.get() || Freelook.cameraActive() || idleTicks < 40 || clock < nextCaptureAt) return;
        double need = confidence.get() / 100.0;
        Spot best = null;
        double bestD = Double.MAX_VALUE;
        for (Spot s : shown) {
            Verdict v = s.verdict;
            if ((s.flags & (CAPTURED | DISMISSED)) != 0 || !shows(s)) continue;
            if (v.type == Type.ACTIVITY || v.type == Type.NATURAL_SPAWNER || v.type == Type.TRACES || v.confidence < need) continue;
            if (captureTries.getOrDefault(BlockPos.asLong(s.anchorX, s.anchorY, s.anchorZ), 0) >= 2) continue;
            if (mc.world.getChunkManager().getWorldChunk(s.anchorX >> 4, s.anchorZ >> 4, false) == null) continue; // not loaded: nothing to see
            double d = dist2(s, p.getPos());
            if (d < bestD) {
                bestD = d;
                best = s;
            }
        }
        if (best == null) return;
        Spot target = best;
        captureTries.merge(BlockPos.asLong(target.anchorX, target.anchorY, target.anchorZ), 1, Integer::sum);
        nextCaptureAt = clock + 100;
        double[] view = vantage(mc.world, target, false, p.getEyePos());
        Freelook.startCapture(view, img -> {
            if (img == null) return; // you moved or something happened: tried again later
            captured.add(target.anchorX, target.anchorY, target.anchorZ);
            target.flags |= CAPTURED;
            memoryDirty = true;
            marksDirty = true;
            saveShot(target, img, "find");
        });
    }

    /** Saves a picture of a find (off the game thread) and puts a link to it in chat. */
    public void saveShot(Spot s, NativeImage img, String what) {
        MinecraftClient mc = MinecraftClient.getInstance();
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss"));
        String name = what + "_" + s.verdict.type.name().toLowerCase(Locale.ROOT) + "_" + s.centerX + "_" + s.centerY + "_" + s.centerZ + "_" + stamp + ".png";
        Path file = captureDir().resolve(name);
        String title = title(s);
        int x = s.centerX, y = s.centerY, z = s.centerZ;
        IO.execute(() -> {
            boolean ok = false;
            try {
                Files.createDirectories(file.getParent());
                img.writeTo(file);
                ok = true;
            } catch (Exception e) {
                Log.warn("Base Finder couldn't save a capture: " + e.getMessage());
            } finally {
                img.close();
            }
            boolean saved = ok;
            mc.execute(() -> shotSaved(mc, title, x, y, z, file, saved));
        });
    }

    private static void shotSaved(MinecraftClient mc, String title, int x, int y, int z, Path file, boolean ok) {
        if (!ok) {
            WraithClient.get().notifications().warn("Base Finder", "Couldn't save the capture of " + title);
            return;
        }
        if (mc.inGameHud != null) {
            String path = file.toAbsolutePath().toString();
            MutableText link = Text.literal(file.getFileName().toString())
                    .setStyle(Style.EMPTY.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, path)).withUnderline(true).withColor(Formatting.AQUA));
            mc.inGameHud.getChatHud().addMessage(Text.literal("[Wraith] ").formatted(Formatting.LIGHT_PURPLE)
                    .append(Text.literal("Captured " + title + " at " + x + " " + y + " " + z + ": ").formatted(Formatting.GRAY)).append(link));
        }
        WraithClient.get().notifications().info("Captured: " + title, x + " " + y + " " + z + " (link in chat)");
    }

    private Path captureDir() {
        String[] p = place.split("\\|", 2);
        String server = p[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
        String d = p.length > 1 ? p[1].replaceAll("[^a-zA-Z0-9._-]", "_") : "world";
        return FabricLoader.getInstance().getGameDir().resolve("wraith").resolve("basefinder").resolve("captures").resolve(server).resolve(d);
    }

    // ------------------------------------------------------------------ where to look at a find from

    /**
     * Where to look at a find from: {x, y, z, yaw, pitch} (the camera's eye, then which way).
     * Without X-ray: the open spot in or right next to it that sees the most of what gave it away
     * (most telling first), a few blocks back. With X-ray ({@code outside}), when it isn't loaded
     * (remembered from before), or when nothing's in sight from anywhere open: back and above it,
     * from your side.
     */
    public static double[] vantage(ClientWorld w, Spot s, boolean outside, Vec3d from) {
        boolean loaded = w.getChunkManager().getWorldChunk(s.anchorX >> 4, s.anchorZ >> 4, false) != null;
        if (!outside && loaded && s.verdict.type != Type.ACTIVITY) {
            double[] in = inside(w, s);
            if (in != null) return in;
        }
        double cx = (s.minX + s.maxX + 1) / 2.0, cy = (s.minY + s.maxY + 1) / 2.0, cz = (s.minZ + s.maxZ + 1) / 2.0;
        if (!s.hasBox()) {
            cx = s.centerX + 0.5;
            cy = s.centerY + 0.5;
            cz = s.centerZ + 0.5;
        }
        double size = s.hasBox() ? Math.max(s.maxX - s.minX, Math.max(s.maxY - s.minY, s.maxZ - s.minZ)) + 1 : 8;
        double d = MathHelper.clamp(size * 0.9 + 6, 8, 48);
        double hx = from.x - cx, hz = from.z - cz, hl = Math.sqrt(hx * hx + hz * hz);
        if (hl < 1e-3) {
            hx = 0;
            hz = 1;
            hl = 1;
        }
        double el = Math.toRadians(35);
        double px = cx + hx / hl * d * Math.cos(el), py = cy + d * Math.sin(el), pz = cz + hz / hl * d * Math.cos(el);
        return look(px, py, pz, cx, cy, cz);
    }

    private static double[] look(double px, double py, double pz, double tx, double ty, double tz) {
        double dx = tx - px, dy = ty - py, dz = tz - pz;
        double h = Math.sqrt(dx * dx + dz * dz);
        double yaw = MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        double pitch = -Math.toDegrees(Math.atan2(dy, Math.max(h, 1e-6)));
        return new double[]{px, py, pz, yaw, MathHelper.clamp(pitch, -90, 90)};
    }

    private static boolean roomy(BlockState st) { return st.isAir() || st.isOf(Blocks.WATER); }

    private static double[] inside(ClientWorld w, Spot s) {
        int nt = Math.min(16, s.spots.size());
        if (nt == 0) return null;
        List<int[]> targets = s.spots.subList(0, nt);
        // open spots next to what gave it away, up to 4 blocks out
        LinkedHashSet<Long> cand = new LinkedHashSet<>();
        BlockPos.Mutable m = new BlockPos.Mutable();
        outer:
        for (int[] t : targets) {
            for (Direction d : Direction.values()) {
                for (int step = 1; step <= 4; step++) {
                    int x = t[0] + d.getOffsetX() * step, y = t[1] + d.getOffsetY() * step, z = t[2] + d.getOffsetZ() * step;
                    if (!roomy(w.getBlockState(m.set(x, y, z)))) break;
                    cand.add(BlockPos.asLong(x, y, z));
                    if (cand.size() >= 96) break outer;
                }
            }
        }
        double best = 0;
        double[] out = null;
        for (long c : cand) {
            double ex = BlockPos.unpackLongX(c) + 0.5, ey = BlockPos.unpackLongY(c) + 0.5, ez = BlockPos.unpackLongZ(c) + 0.5;
            double score = 0, sx = 0, sy = 0, sz = 0;
            int seen = 0;
            for (int i = 0; i < targets.size(); i++) {
                int[] t = targets.get(i);
                if (!clear(w, m, ex, ey, ez, t[0], t[1], t[2])) continue;
                score += i < 6 ? 3 : 1;
                sx += t[0] + 0.5;
                sy += t[1] + 0.5;
                sz += t[2] + 0.5;
                seen++;
            }
            if (seen == 0) continue;
            double mx = sx / seen, my = sy / seen, mz = sz / seen;
            double dist = Math.sqrt((mx - ex) * (mx - ex) + (my - ey) * (my - ey) + (mz - ez) * (mz - ez));
            score += 0.5 * Math.min(dist, 5); // a little room to see it all
            if (score > best) {
                best = score;
                out = look(ex, ey, ez, mx, my, mz);
            }
        }
        return out;
    }

    /** Whether nothing solid stands between an eye and the middle of a block. */
    private static boolean clear(ClientWorld w, BlockPos.Mutable m, double ex, double ey, double ez, int tx, int ty, int tz) {
        double dx = tx + 0.5 - ex, dy = ty + 0.5 - ey, dz = tz + 0.5 - ez;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len > 24) return false;
        int n = Math.max(1, (int) Math.ceil(len / 0.3));
        int lx = Integer.MIN_VALUE, ly = 0, lz = 0;
        for (int i = 1; i < n; i++) {
            double f = i / (double) n;
            int bx = MathHelper.floor(ex + dx * f), by = MathHelper.floor(ey + dy * f), bz = MathHelper.floor(ez + dz * f);
            if (bx == lx && by == ly && bz == lz) continue;
            lx = bx;
            ly = by;
            lz = bz;
            if (bx == tx && by == ty && bz == tz) return true;
            if (w.getBlockState(m.set(bx, by, bz)).isOpaqueFullCube()) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ memory

    private static String serverName(MinecraftClient mc) {
        ServerInfo server = mc.getCurrentServerEntry();
        if (server != null) return server.address;
        if (mc.isInSingleplayer() && mc.getServer() != null) return "singleplayer-" + mc.getServer().getSaveProperties().getLevelName();
        return "unknown";
    }

    private static String placeKey(MinecraftClient mc) { return serverName(mc) + "|" + mc.world.getRegistryKey().getValue(); }

    private Path memoryFile() {
        String[] p = place.split("\\|", 2);
        String server = p[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
        String d = p.length > 1 ? p[1].replaceAll("[^a-zA-Z0-9._-]", "_") : "world";
        return FabricLoader.getInstance().getGameDir().resolve("wraith").resolve("basefinder").resolve(server).resolve(d + ".txt");
    }

    private static final String HEADER = "# Wraith Base Finder memory v2 | ";

    private void clearMarks() {
        announced.clear();
        dismissed.clear();
        confirmed.clear();
        captured.clear();
        captureTries.clear();
    }

    private void enter(MinecraftClient mc, String here) {
        save();
        place = here;
        dim = Dim.of(mc.world.getRegistryKey().getValue().toString());
        blockFacts.clear();
        entityFacts.clear();
        clearMarks();
        judged = List.of();
        shown = List.of();
        memoryDirty = false;
        factsDirty = true;
        idleTicks = 0;
        if (!remember.get()) return;
        Path f = memoryFile();
        if (!Files.exists(f)) return;
        try {
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            if (lines.isEmpty() || !lines.get(0).startsWith(HEADER)) return; // an older Base Finder's memory: starts again
            for (String line : lines) {
                if (line.length() < 2 || line.startsWith("#")) continue;
                char t = line.charAt(0);
                String rest = line.substring(2);
                Marks marks = switch (t) {
                    case 'A' -> announced;
                    case 'D' -> dismissed;
                    case 'C' -> confirmed;
                    case 'P' -> captured;
                    default -> null;
                };
                if (marks != null) {
                    marks.parse(rest);
                    continue;
                }
                Facts facts = Facts.fromLine(rest);
                if (facts == null) continue;
                (t == 'E' ? entityFacts : blockFacts).put(BaseMath.key(facts.cx, facts.cz), facts);
            }
        } catch (Exception e) {
            Log.warn("Base Finder couldn't read its memory: " + e.getMessage());
        }
    }

    /** Saves what it remembers now (the game is closing). */
    public void saveNow() {
        if (isEnabled()) save();
    }

    private void save() {
        if (place.isEmpty() || !memoryDirty || !remember.get()) return;
        memoryDirty = false;
        try {
            // the biggest worlds: keep the most recent 60,000 chunks with anything in them
            List<Facts> keep = new ArrayList<>(blockFacts.values());
            if (keep.size() > 60_000) {
                keep.sort((a, b) -> Long.compare(b.scannedAt, a.scannedAt));
                keep = keep.subList(0, 60_000);
            }
            StringBuilder sb = new StringBuilder(HEADER).append(place).append('\n');
            for (Facts f : keep) sb.append("B ").append(f.toLine()).append('\n');
            for (Facts f : entityFacts.values()) sb.append("E ").append(f.toLine()).append('\n');
            announced.write(sb, 'A');
            dismissed.write(sb, 'D');
            confirmed.write(sb, 'C');
            captured.write(sb, 'P');
            Path file = memoryFile();
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            Log.warn("Base Finder couldn't save its memory: " + e.getMessage());
        }
    }

    private void wipe() {
        blockFacts.clear();
        entityFacts.clear();
        clearMarks();
        judged = List.of();
        shown = List.of();
        scan.clear();
        try {
            if (!place.isEmpty()) Files.deleteIfExists(memoryFile());
        } catch (Exception e) {
            Log.warn("Base Finder couldn't delete its memory: " + e.getMessage());
        }
        WraithClient.get().notifications().info("Base Finder", "Forgot everything for this server and dimension");
    }

    /** Spots marked on finds (announced, dismissed, confirmed, captured), found again by being inside a find's box. */
    private static final class Marks {
        private final Map<Long, List<int[]>> cells = new HashMap<>();

        private static long cell(int x, int z) { return BaseMath.key(x >> 5, z >> 5); }

        void add(int x, int y, int z) { cells.computeIfAbsent(cell(x, z), k -> new ArrayList<>()).add(new int[]{x, y, z}); }

        void clear() { cells.clear(); }

        boolean any(Spot s, int pad) {
            int x0 = (s.hasBox() ? s.minX : s.centerX) - pad, x1 = (s.hasBox() ? s.maxX : s.centerX) + pad;
            int z0 = (s.hasBox() ? s.minZ : s.centerZ) - pad, z1 = (s.hasBox() ? s.maxZ : s.centerZ) + pad;
            int y0 = (s.hasBox() ? s.minY : s.centerY) - pad, y1 = (s.hasBox() ? s.maxY : s.centerY) + pad;
            for (int cx = x0 >> 5; cx <= x1 >> 5; cx++) {
                for (int cz = z0 >> 5; cz <= z1 >> 5; cz++) {
                    List<int[]> l = cells.get(BaseMath.key(cx, cz));
                    if (l == null) continue;
                    for (int[] p : l) if (p[0] >= x0 && p[0] <= x1 && p[1] >= y0 && p[1] <= y1 && p[2] >= z0 && p[2] <= z1) return true;
                }
            }
            return false;
        }

        void parse(String s) {
            String[] v = s.trim().split(",");
            if (v.length != 3) return;
            try {
                add(Integer.parseInt(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2]));
            } catch (NumberFormatException ignored) {
            }
        }

        void write(StringBuilder sb, char tag) {
            for (List<int[]> l : cells.values())
                for (int[] p : l) sb.append(tag).append(' ').append(p[0]).append(',').append(p[1]).append(',').append(p[2]).append('\n');
        }
    }

    /** Called by Freelook's tour: the find a camera is looking at (by its most telling block), or null. */
    public Spot findAt(int[] anchor) {
        if (anchor == null) return null;
        for (Spot s : shown) if (s.anchorX == anchor[0] && s.anchorY == anchor[1] && s.anchorZ == anchor[2]) return s;
        for (Spot s : shown) if (s.near(anchor[0], anchor[1], anchor[2], 0)) return s; // judged again since: the find that has it now
        return null;
    }

    /** For Freelook's tour: a screenshot of what you're looking at, saved as confirmed. */
    public Consumer<NativeImage> confirmShot(Spot s) {
        return img -> {
            if (img != null) saveShot(s, img, "confirmed");
        };
    }
}
