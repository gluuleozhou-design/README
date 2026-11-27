// Base Finder's offline check (v2): every structure vanilla 1.21.4 generates, player litter, real bases.
// Run (from the repo root):
//   git clone --depth 1 -b 1.21.4-data https://github.com/misode/mcmeta /tmp/mcdata
//   javac -d /tmp/bt src/main/java/dev/wraith/bases/BaseMath.java tools/BaseTest.java
//   java -cp /tmp/bt BaseTest /tmp/mcdata/data/minecraft/structure      (SHOW=1 prints every verdict)
import dev.wraith.bases.BaseMath;
import dev.wraith.bases.BaseMath.Dim;
import dev.wraith.bases.BaseMath.Facts;
import dev.wraith.bases.BaseMath.Kind;
import dev.wraith.bases.BaseMath.Spot;
import dev.wraith.bases.BaseMath.Type;
import dev.wraith.bases.BaseMath.Verdict;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/**
 * Base Finder against reality.
 * <ul>
 *   <li>Every structure vanilla 1.21.4 generates (Mojang's own structure files), placed where the
 *   game puts them, alone and assembled into whole structures, plus the ones built in code: none
 *   may be reported.</li>
 *   <li>What players leave lying around on a busy server (an ender chest and a crafting table at
 *   the top of a hole, a miner's camp at the bottom of one), thousands of random mixes: none may
 *   be reported.</li>
 *   <li>Real bases, stashes, regears, spawner bases, trading halls, valuables: all must be, with
 *   the right type.</li>
 * </ul>
 */
public final class BaseTest {
    static final double FLAG = 0.85;
    static int pass, fail;

    public static void main(String[] a) throws Exception {
        Path root = Paths.get(a[0]);
        structures(root);
        codeStructures();
        litter();
        players();
        grouping();
        timeClues();
        keeping();
        roundTrip();
        System.out.println(pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    static void check(boolean ok, String what) {
        if (System.getenv("SHOW") != null && what.contains(":")) System.out.println("  " + what);
        if (ok) pass++;
        else {
            fail++;
            System.out.println("FAIL " + what);
        }
    }

    /** What the module would report with its defaults (natural spawners and long-loaded areas aside). */
    static boolean reported(Spot s) {
        Verdict v = s.verdict;
        if (v.type == Type.NATURAL_SPAWNER || v.type == Type.ACTIVITY) return false;
        return v.anchored && v.confidence >= FLAG;
    }

    // ------------------------------------------------------------------ NBT

    static Object readNbt(Path p) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(p))))) {
            byte t = in.readByte();
            in.readUTF();
            return payload(in, t);
        }
    }

    static Object payload(DataInputStream in, byte t) throws IOException {
        switch (t) {
            case 1: return in.readByte();
            case 2: return in.readShort();
            case 3: return in.readInt();
            case 4: return in.readLong();
            case 5: return in.readFloat();
            case 6: return in.readDouble();
            case 7: { int n = in.readInt(); in.skipBytes(n); return null; }
            case 8: return in.readUTF();
            case 9: {
                byte et = in.readByte();
                int n = in.readInt();
                List<Object> l = new ArrayList<>();
                for (int i = 0; i < n; i++) l.add(payload(in, et));
                return l;
            }
            case 10: {
                Map<String, Object> m = new HashMap<>();
                while (true) {
                    byte tt = in.readByte();
                    if (tt == 0) return m;
                    String name = in.readUTF();
                    m.put(name, payload(in, tt));
                }
            }
            case 11: { int n = in.readInt(); int[] v = new int[n]; for (int i = 0; i < n; i++) v[i] = in.readInt(); return v; }
            case 12: { int n = in.readInt(); for (int i = 0; i < n; i++) in.readLong(); return null; }
            default: throw new IOException("tag " + t);
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> m(Object o) { return o == null ? Map.of() : (Map<String, Object>) o; }

    @SuppressWarnings("unchecked")
    static List<Object> l(Object o) { return o == null ? List.of() : (List<Object>) o; }

    // ------------------------------------------------------------------ structures

    record Placement(Dim dim, int baseY, boolean wet, int depth) {}

    static List<Placement> placements(String family) {
        Dim o = Dim.OVERWORLD;
        return switch (family) {
            case "ancient_city" -> List.of(new Placement(o, -51, false, 63));
            case "trial_chambers" -> List.of(new Placement(o, -40, false, 63), new Placement(o, -20, false, 63));
            case "village", "pillager_outpost", "woodland_mansion" -> List.of(new Placement(o, 64, false, 0));
            case "igloo" -> List.of(new Placement(o, 64, false, 0));
            case "shipwreck", "underwater_ruin" -> List.of(new Placement(o, 40, true, 12));
            case "ruined_portal" -> List.of(new Placement(o, 64, false, 0), new Placement(o, 20, false, 40), new Placement(o, -30, false, 63),
                    new Placement(Dim.NETHER, 40, false, 20));
            case "trail_ruins" -> List.of(new Placement(o, 60, false, 4), new Placement(o, 40, false, 20));
            case "fossil" -> List.of(new Placement(o, -20, false, 63));
            case "bastion", "nether_fossils" -> List.of(new Placement(Dim.NETHER, 40, false, 20));
            case "end_city" -> List.of(new Placement(Dim.END, 70, false, 0));
            default -> List.of(new Placement(o, 64, false, 0));
        };
    }

    /** One structure file's traces as chunk facts, placed with its corner at (ox, baseY, oz). */
    static void place(Map<String, Object> nbt, int paletteIndex, Placement pl, int ox, int oz, Map<Long, Facts> into) {
        List<Object> pal;
        if (nbt.containsKey("palette")) pal = l(nbt.get("palette"));
        else pal = l(l(nbt.get("palettes")).get(paletteIndex));
        Kind[] kinds = new Kind[pal.size()];
        String[] names = new String[pal.size()];
        for (int i = 0; i < pal.size(); i++) {
            Map<String, Object> st = m(pal.get(i));
            Map<String, Object> props = m(st.get("Properties"));
            names[i] = (String) st.get("Name");
            kinds[i] = BaseMath.kindOf(names[i], k -> (String) props.get(k));
        }
        Map<Long, String> at = new HashMap<>();
        for (Object bo : l(nbt.get("blocks"))) {
            Map<String, Object> b = m(bo);
            List<Object> pos = l(b.get("pos"));
            at.put(pk((Integer) pos.get(0), (Integer) pos.get(1), (Integer) pos.get(2)), names[(Integer) b.get("state")]);
        }
        for (Object bo : l(nbt.get("blocks"))) {
            Map<String, Object> b = m(bo);
            int s = (Integer) b.get("state");
            Kind k = kinds[s];
            if (k == null) continue;
            List<Object> pos = l(b.get("pos"));
            int lx = (Integer) pos.get(0), ly = (Integer) pos.get(1), lz = (Integer) pos.get(2);
            int x = ox + lx, y = pl.baseY() + ly, z = oz + lz;
            Facts f = into.computeIfAbsent(BaseMath.key(x >> 4, z >> 4), kk -> new Facts(x >> 4, z >> 4));
            if (k == Kind.SPAWNER) {
                String mob = (String) m(m(m(b.get("nbt")).get("SpawnData")).get("entity")).getOrDefault("id", "");
                f.spawners.add(mob + "@" + x + "," + y + "," + z + "#" + flags(at, lx, ly, lz) + "#" + pl.depth());
                continue;
            }
            k = BaseMath.refine(k, y, pl.wet());
            if (k == null) continue;
            f.add(k, x, y, z, pl.depth());
        }
        for (Object eo : l(nbt.get("entities"))) {
            Map<String, Object> e = m(eo);
            String id = (String) m(e.get("nbt")).getOrDefault("id", "");
            List<Object> bp = l(e.get("blockPos"));
            if (bp.isEmpty()) continue;
            int x = ox + (Integer) bp.get(0), y = pl.baseY() + (Integer) bp.get(1), z = oz + (Integer) bp.get(2);
            Kind k = switch (id) {
                case "minecraft:armor_stand" -> Kind.ARMOR_STAND;
                case "minecraft:villager" -> Kind.VILLAGER;
                case "minecraft:item_frame", "minecraft:glow_item_frame" -> Kind.FRAME_FILLED;
                default -> null;
            };
            if (k == null) continue;
            into.computeIfAbsent(BaseMath.key(x >> 4, z >> 4), kk -> new Facts(x >> 4, z >> 4)).add(k, x, y, z, pl.depth());
        }
    }

    static long pk(int x, int y, int z) { return ((long) (x & 0xFFFFF) << 40) | ((long) (z & 0xFFFFF) << 20) | (y & 0xFFFFF); }

    /** A spawner's surroundings, the way the scanner reads them. */
    static String flags(Map<Long, String> at, int x, int y, int z) {
        StringBuilder f = new StringBuilder();
        String below = at.getOrDefault(pk(x, y - 1, z), "");
        if (below.equals("minecraft:cobblestone") || below.equals("minecraft:mossy_cobblestone")) f.append('f');
        if (near(at, x, y, z, 4, "minecraft:mossy_cobblestone")) f.append('m');
        if (near(at, x, y, z, 3, "minecraft:cobweb")) f.append('w');
        if (near(at, x, y, z, 3, "minecraft:stone_bricks", "minecraft:mossy_stone_bricks", "minecraft:cracked_stone_bricks")) f.append('b');
        if (near(at, x, y, z, 3, "minecraft:nether_bricks", "minecraft:nether_brick_fence")) f.append('n');
        if (near(at, x, y, z, 3, "minecraft:polished_blackstone_bricks", "minecraft:cracked_polished_blackstone_bricks", "minecraft:gilded_blackstone",
                "minecraft:polished_blackstone_brick_stairs", "minecraft:polished_blackstone_brick_slab")) f.append('k');
        return f.toString();
    }

    static boolean near(Map<Long, String> at, int x, int y, int z, int r, String... names) {
        Set<String> want = Set.of(names);
        for (int dx = -r; dx <= r; dx++)
            for (int dy = -r; dy <= r; dy++)
                for (int dz = -r; dz <= r; dz++)
                    if (want.contains(at.getOrDefault(pk(x + dx, y + dy, z + dz), ""))) return true;
        return false;
    }

    /**
     * What always surrounds a structure in the world: ancient cities only generate in the deep
     * dark, which is covered in sculk patches; woodland mansion rooms are enclosed by the dark oak
     * walls and floors the game builds around them in code; trial chamber decorations sit inside
     * tuff brick chambers.
     */
    static void surroundings(String family, Placement pl, Map<Long, Facts> facts) {
        for (Facts f : facts.values()) {
            if (family.equals("ancient_city")) for (int i = 0; i < 6; i++) f.add(Kind.SIG_SCULK, f.cx * 16 + i, pl.baseY() - 1, f.cz * 16, pl.depth());
            if (family.equals("trial_chambers")) for (int i = 0; i < 20; i++) f.add(Kind.SIG_TUFF, f.cx * 16 + i % 16, pl.baseY(), f.cz * 16 + i / 16, pl.depth());
            if (family.equals("woodland_mansion"))
                for (int i = 0; i < 80; i++) f.add(Kind.SIG_DARK_OAK, f.cx * 16 + i % 16, pl.baseY(), f.cz * 16 + i / 16, pl.depth());
        }
    }

    static int flagged(Map<Long, Facts> facts, Dim d, String what, boolean print) {
        int n = 0;
        for (Spot s : BaseMath.spots(facts, Map.of(), d)) {
            if (!reported(s)) continue;
            n++;
            if (print) System.out.println("  REPORTED " + what + ": " + desc(s.verdict));
        }
        return n;
    }

    static void structures(Path root) throws IOException {
        List<Path> files = new ArrayList<>();
        try (var st = Files.walk(root)) {
            st.filter(p -> p.toString().endsWith(".nbt")).forEach(files::add);
        }
        Collections.sort(files);
        Map<String, List<Map<String, Object>>> byFamily = new TreeMap<>();
        int pieces = 0, flags = 0;
        for (Path p : files) {
            String rel = root.relativize(p).toString().replace('\\', '/');
            String family = rel.substring(0, rel.indexOf('/'));
            Map<String, Object> nbt = m(readNbt(p));
            String[] parts = rel.split("/");
            String group = parts.length > 2 ? parts[0] + "/" + parts[1] : family;
            byFamily.computeIfAbsent(group, k -> new ArrayList<>()).add(nbt);
            int palettes = nbt.containsKey("palettes") ? l(nbt.get("palettes")).size() : 1;
            for (Placement pl : placements(family)) {
                for (int pi = 0; pi < palettes; pi++) {
                    Map<Long, Facts> facts = new HashMap<>();
                    place(nbt, pi, pl, 0, 0, facts);
                    surroundings(family, pl, facts);
                    pieces++;
                    flags += flagged(facts, pl.dim(), rel + " @y" + pl.baseY() + " " + pl.dim(), true);
                }
            }
        }
        // an igloo: the dome at the surface with its ladder shaft and basement below it, in one column
        {
            Map<Long, Facts> igloo = new HashMap<>();
            place(m(readNbt(root.resolve("igloo/top.nbt"))), 0, new Placement(Dim.OVERWORLD, 66, false, 0), 0, 0, igloo);
            place(m(readNbt(root.resolve("igloo/middle.nbt"))), 0, new Placement(Dim.OVERWORLD, 57, false, 8), 2, 2, igloo);
            place(m(readNbt(root.resolve("igloo/bottom.nbt"))), 0, new Placement(Dim.OVERWORLD, 48, false, 18), 0, 0, igloo);
            check(flagged(igloo, Dim.OVERWORLD, "igloo with basement", true) == 0, "a whole igloo isn't reported");
        }
        check(flags == 0, "no structure piece is reported (" + pieces + " pieces placed, " + flags + " reported)");
        System.out.println("structure pieces: " + pieces + " placements of " + files.size() + " files, " + flags + " reported");

        Random r = new Random(7);
        int assemblies = 0, aflags = 0;
        for (Map.Entry<String, List<Map<String, Object>>> e : byFamily.entrySet()) {
            String family = e.getKey().split("/")[0];
            List<Map<String, Object>> list = e.getValue();
            int typical = switch (family) {
                case "ancient_city" -> 45;
                case "trial_chambers" -> 60;
                case "village" -> 18;
                case "bastion" -> 25;
                case "end_city" -> 14;
                case "woodland_mansion" -> 40;
                case "trail_ruins" -> 10;
                case "pillager_outpost" -> 6;
                default -> 2;
            };
            for (int t = 0; t < 60; t++) {
                for (Placement pl : placements(family)) {
                    Map<Long, Facts> facts = new HashMap<>();
                    int n = Math.max(1, typical / 2 + r.nextInt(typical));
                    int side = (int) Math.ceil(Math.sqrt(n));
                    for (int i = 0; i < n; i++) {
                        Map<String, Object> nbt = list.get(r.nextInt(list.size()));
                        int palettes = nbt.containsKey("palettes") ? l(nbt.get("palettes")).size() : 1;
                        place(nbt, r.nextInt(palettes), pl, (i % side) * 12, (i / side) * 12, facts);
                    }
                    surroundings(family, pl, facts);
                    assemblies++;
                    aflags += flagged(facts, pl.dim(), e.getKey() + " x" + n + " @y" + pl.baseY(), aflags < 12);
                }
            }
        }
        check(aflags == 0, "no assembled structure is reported (" + assemblies + " assemblies, " + aflags + " reported)");
        System.out.println("assembled structures: " + assemblies + ", " + aflags + " reported");
    }

    // ------------------------------------------------------------------ helpers

    static Facts chunk(int cx, int cz) { return new Facts(cx, cz); }

    /** n blocks of kind k laid out in the chunk from height y, {@code depth} blocks under the surface. */
    static void put(Facts f, Kind k, int n, int y, int depth) {
        for (int i = 0; i < n; i++) f.add(k, f.cx * 16 + (i % 16), y + (i / 256), f.cz * 16 + ((i / 16) % 16), depth);
    }

    /** n blocks of kind k scattered in a small room around (x, y, z). */
    static void room(Map<Long, Facts> m, Kind k, int n, int x, int y, int z, int depth, Random r) {
        for (int i = 0; i < n; i++) {
            int bx = x + r.nextInt(9) - 4, by = y + r.nextInt(3), bz = z + r.nextInt(9) - 4;
            m.computeIfAbsent(BaseMath.key(bx >> 4, bz >> 4), kk -> new Facts(bx >> 4, bz >> 4)).add(k, bx, by, bz, depth);
        }
    }

    static Facts at(Map<Long, Facts> m, int x, int z) { return m.computeIfAbsent(BaseMath.key(x >> 4, z >> 4), kk -> new Facts(x >> 4, z >> 4)); }

    static Verdict best(Map<Long, Facts> m, Dim d) {
        Verdict best = null;
        for (Spot s : BaseMath.spots(m, Map.of(), d)) {
            Verdict v = s.verdict;
            if (v.type == Type.NATURAL_SPAWNER || v.type == Type.ACTIVITY) continue;
            if (best == null || v.confidence > best.confidence) best = v;
        }
        return best;
    }

    static Verdict one(Facts f, Dim d) {
        Map<Long, Facts> m = new HashMap<>();
        m.put(BaseMath.key(f.cx, f.cz), f);
        return best(m, d);
    }

    static boolean quiet(Verdict v) { return v == null || !v.anchored || v.confidence < FLAG; }

    static String desc(Verdict v) {
        if (v == null) return "nothing";
        return v.type + " " + Math.round(v.confidence * 100) + "% (z " + String.format("%.2f", v.z) + ") ungriefed " + Math.round(v.ungriefed * 100)
                + "% depth " + v.depth + " | " + String.join("; ", v.reasons) + (v.griefSigns.isEmpty() ? "" : " | grief: " + v.griefSigns);
    }

    // ------------------------------------------------------------------ structures the game builds in code

    static void codeStructures() {
        Dim o = Dim.OVERWORLD;
        Facts f;
        // mineshaft corridor with its cave spider spawner in cobwebs
        f = chunk(0, 0); put(f, Kind.SIG_RAIL, 14, -20, 40); put(f, Kind.SIG_COBWEB, 12, -20, 40); put(f, Kind.SIG_MINE_FENCE, 30, -20, 40);
        f.spawners.add("minecraft:cave_spider@3,-20,4#w#40");
        check(quiet(one(f, o)), "mineshaft with a cave spider spawner");
        // dungeons: mossy floor, chests, a zombie spawner; two in one chunk
        f = chunk(1, 0); put(f, Kind.SIG_MOSSY_COBBLE, 9, -30, 50); put(f, Kind.CHEST, 2, -30, 50); f.spawners.add("minecraft:zombie@20,-30,4#fm#50");
        check(quiet(one(f, o)), "dungeon");
        f = chunk(1, 1); put(f, Kind.SIG_MOSSY_COBBLE, 14, 10, 30); put(f, Kind.CHEST, 4, 10, 30);
        f.spawners.add("minecraft:skeleton@18,10,20#fm#30"); f.spawners.add("minecraft:spider@26,12,24#fm#30");
        check(quiet(one(f, o)), "two dungeons in one chunk");
        // stronghold room with library and portal (eyes unplaced), silverfish spawner on its stairs
        f = chunk(2, 0); put(f, Kind.SIG_STONE_BRICKS, 600, -10, 50); put(f, Kind.SIG_INFESTED_BRICKS, 8, -10, 50); put(f, Kind.SIG_IRON_BARS, 24, -10, 50);
        put(f, Kind.TORCH, 30, -10, 50); put(f, Kind.BOOKSHELF, 80, -10, 50); put(f, Kind.CHEST, 4, -10, 50); put(f, Kind.SIG_PORTAL_FRAME, 12, -10, 50);
        put(f, Kind.SIG_COBWEB, 10, -10, 50); f.spawners.add("minecraft:silverfish@40,-9,8#b#50");
        check(quiet(one(f, o)), "stronghold");
        // desert temple, jungle temple, swamp hut
        f = chunk(3, 0); put(f, Kind.SIG_CHISELED_SANDSTONE, 6, 64, 0); put(f, Kind.TNT, 9, 52, 12); put(f, Kind.CHEST, 4, 52, 12); put(f, Kind.SIG_SUSPICIOUS, 4, 60, 2);
        check(quiet(one(f, o)), "desert temple");
        f = chunk(4, 0); put(f, Kind.SIG_MOSSY_COBBLE, 60, 66, 0); put(f, Kind.SIG_TRIPWIRE_HOOK, 4, 66, 0); put(f, Kind.DISPENSER, 2, 66, 0);
        put(f, Kind.STICKY_PISTON, 3, 66, 0); put(f, Kind.REPEATER, 4, 66, 0); put(f, Kind.CHEST, 2, 66, 0);
        check(quiet(one(f, o)), "jungle temple");
        f = chunk(5, 0); put(f, Kind.SIG_POTTED_MUSHROOM, 1, 66, 0); put(f, Kind.CRAFTING_TABLE, 1, 66, 0); put(f, Kind.CAULDRON, 1, 66, 0);
        check(quiet(one(f, o)), "swamp hut");
        // ocean monument: prismarine, lots of sea lanterns (not all touching water), its gold blocks
        f = chunk(6, 0); put(f, Kind.PRISMARINE, 3000, 40, 20); put(f, Kind.SEA_LANTERN, 70, 40, 20); put(f, Kind.GOLD_BLOCK, 8, 45, 15);
        check(quiet(one(f, o)), "ocean monument");
        f = chunk(7, 0); put(f, Kind.CHEST, 1, 58, 2);
        check(quiet(one(f, o)), "buried treasure");
        // fresh geode, deep dark sculk and lava-lake obsidian
        f = chunk(9, 0); f.budding = 12; f.buddingFree = 11; f.faces = 22; f.occupied = 4; f.stageSum = 10; f.clusters = 1;
        check(quiet(one(f, o)) && BaseMath.amethystHours(f) < 0, "freshly generated geode shows nothing");
        f = chunk(10, 0); put(f, Kind.SIG_SCULK, 30, -50, 63); put(f, Kind.SIG_OBSIDIAN, 40, -55, 63);
        check(quiet(one(f, o)), "deep dark sculk and lava-lake obsidian");
        // Nether fortress, End exit portal
        f = chunk(0, 5); put(f, Kind.NETHER_BRICKS, 3000, 60, 30); put(f, Kind.CHEST, 4, 60, 30); put(f, Kind.NETHER_WART, 20, 60, 30);
        f.spawners.add("minecraft:blaze@2,62,82#n#30"); f.spawners.add("minecraft:blaze@40,62,90#n#30");
        check(quiet(one(f, Dim.NETHER)), "nether fortress");
        f = chunk(0, 0); put(f, Kind.END_PORTAL, 20, 62, 0); put(f, Kind.TORCH, 4, 64, 0); put(f, Kind.DRAGON_EGG, 1, 66, 0); put(f, Kind.END_CRYSTAL, 4, 64, 0);
        check(quiet(one(f, Dim.END)), "End exit portal with the egg");
        // a village made of loose parts
        f = chunk(11, 0); put(f, Kind.BELL, 1, 66, 0); put(f, Kind.SIG_DIRT_PATH, 40, 65, 0); put(f, Kind.BED, 8, 66, 0); put(f, Kind.CHEST, 4, 66, 0);
        put(f, Kind.FURNACE, 3, 66, 0); put(f, Kind.WORKSTATION, 6, 66, 0); put(f, Kind.TORCH, 20, 67, 0); put(f, Kind.LANTERN, 4, 67, 0);
        put(f, Kind.VILLAGER, 12, 66, 0); put(f, Kind.FARMLAND, 40, 65, 0); put(f, Kind.CROP, 40, 66, 0); put(f, Kind.JACK_O_LANTERN, 2, 66, 0);
        check(quiet(one(f, o)), "village");
        // natural spawners are their own finds, never bases
        Map<Long, Facts> dung = new HashMap<>();
        Facts df = at(dung, 100, 100);
        put(df, Kind.SIG_MOSSY_COBBLE, 9, -30, 50);
        df.spawners.add("minecraft:skeleton@100,-30,100#fm#50");
        int naturals = 0;
        for (Spot s : BaseMath.spots(dung, Map.of(), o)) if (s.verdict.type == Type.NATURAL_SPAWNER) naturals++;
        check(naturals == 1 && quiet(best(dung, o)), "a dungeon spawner is a natural spawner find, not a base");
    }

    // ------------------------------------------------------------------ what players leave lying around

    static final Kind[] SURFACE_LITTER = {Kind.ENDER_CHEST, Kind.CRAFTING_TABLE, Kind.FURNACE, Kind.BED, Kind.CHEST, Kind.TORCH, Kind.BOAT, Kind.SIGN,
            Kind.SCAFFOLDING, Kind.BARREL, Kind.COBBLED_DEEPSLATE, Kind.GLASS, Kind.FURNACE_LIT, Kind.MINECART, Kind.NETHER_PORTAL, Kind.TAMED};
    static final int[] SURFACE_MAX = {1, 2, 2, 2, 3, 12, 2, 2, 6, 1, 30, 6, 1, 1, 6, 2};
    static final Kind[] CAMP_LITTER = {Kind.ENDER_CHEST, Kind.CRAFTING_TABLE, Kind.FURNACE, Kind.BED, Kind.CHEST, Kind.TORCH, Kind.COBBLED_DEEPSLATE,
            Kind.FURNACE_LIT, Kind.SIGN};
    static final int[] CAMP_MAX = {1, 1, 2, 1, 1, 20, 40, 1, 1};

    static void litter() {
        Random r = new Random(42);
        int surfaceReported = 0, campReported = 0;
        String example = null;
        for (int t = 0; t < 4000; t++) {
            Map<Long, Facts> m = new HashMap<>();
            int x = r.nextInt(2000) - 1000, z = r.nextInt(2000) - 1000;
            for (int i = 0; i < SURFACE_LITTER.length; i++) {
                int n = r.nextInt(SURFACE_MAX[i] + 1);
                if (r.nextInt(3) == 0) n = 0;
                room(m, SURFACE_LITTER[i], n, x, 66, z, r.nextInt(3), r);
            }
            Verdict v = best(m, Dim.OVERWORLD);
            if (v != null && v.anchored && v.confidence >= FLAG) {
                surfaceReported++;
                if (example == null) example = desc(v);
            }
        }
        check(surfaceReported == 0, "4,000 random piles of surface litter (holes, ender chests, camps): none reported" + (example == null ? "" : ": " + example));
        example = null;
        for (int t = 0; t < 4000; t++) {
            Map<Long, Facts> m = new HashMap<>();
            int x = r.nextInt(2000) - 1000, z = r.nextInt(2000) - 1000, y = -60 + r.nextInt(50);
            for (int i = 0; i < CAMP_LITTER.length; i++) {
                int n = r.nextInt(CAMP_MAX[i] + 1);
                room(m, CAMP_LITTER[i], n, x, y, z, 20 + r.nextInt(44), r);
            }
            Verdict v = best(m, Dim.OVERWORLD);
            if (v != null && v.anchored && v.confidence >= FLAG && v.type != Type.CAMP) {
                campReported++;
                if (example == null) example = desc(v);
            }
        }
        check(campReported == 0, "4,000 random miner's camps deep underground: none reported as a base" + (example == null ? "" : ": " + example));
        // a busy area: litter every 14-24 blocks across 300 blocks doesn't add up into one big find
        Map<Long, Facts> town = new HashMap<>();
        for (int gx = 0; gx < 300; gx += 14 + r.nextInt(11)) {
            for (int gz = 0; gz < 300; gz += 14 + r.nextInt(11)) {
                room(town, Kind.CHEST, 1 + r.nextInt(2), gx, 66, gz, 0, r);
                room(town, Kind.ENDER_CHEST, r.nextInt(2), gx, 66, gz, 0, r);
                room(town, Kind.CRAFTING_TABLE, 1, gx, 66, gz, 0, r);
                room(town, Kind.TORCH, 4, gx, 66, gz, 0, r);
            }
        }
        int townReported = 0;
        for (Spot s : BaseMath.spots(town, Map.of(), Dim.OVERWORLD)) if (reported(s)) townReported++;
        check(townReported == 0, "a busy area with litter every 14-24 blocks doesn't add up into a find (" + townReported + " reported)");
        // the lone ender chest that used to be called a stash
        Map<Long, Facts> ec = new HashMap<>();
        at(ec, 5, 5).add(Kind.ENDER_CHEST, 5, -50, 5, 60);
        Verdict v = best(ec, Dim.OVERWORLD);
        check(quiet(v), "a lone ender chest, even deep underground, isn't a find: " + desc(v));
    }

    // ------------------------------------------------------------------ real bases

    static void players() {
        Dim o = Dim.OVERWORLD;
        Random r = new Random(9);
        Map<Long, Facts> m;
        Verdict v;

        m = new HashMap<>();
        at(m, 8, 8).add(Kind.SHULKER, 8, -58, 8, 63);
        v = best(m, o);
        check(v != null && v.anchored && v.confidence >= FLAG && v.type == Type.REGEAR, "a shulker box hidden deep underground is a regear: " + desc(v));
        m = new HashMap<>();
        at(m, 8, 8).add(Kind.SHULKER, 8, 70, 8, 0);
        v = best(m, o);
        check(quiet(v), "a shulker box at the surface isn't (someone's in the middle of something): " + desc(v));
        m = new HashMap<>();
        room(m, Kind.SHULKER, 2, 40, -55, 40, 60, r);
        room(m, Kind.ENDER_CHEST, 1, 40, -55, 40, 60, r);
        v = best(m, o);
        check(v != null && v.confidence >= FLAG && v.type == Type.REGEAR, "regear (2 shulkers, an ender chest): " + desc(v));

        m = new HashMap<>();
        room(m, Kind.CHEST_DOUBLE, 12, 100, -50, 100, 55, r);
        v = best(m, o);
        check(v != null && v.confidence >= 0.9 && v.type == Type.STASH, "12 double chests deep: stash: " + desc(v));
        m = new HashMap<>();
        room(m, Kind.CHEST, 10, 100, -50, 100, 55, r);
        v = best(m, o);
        check(v != null && v.confidence >= FLAG && v.type == Type.STASH, "10 chests deep: stash: " + desc(v));
        m = new HashMap<>();
        room(m, Kind.CHEST_DOUBLE, 30, 0, -50, 0, 55, r);
        room(m, Kind.SHULKER, 6, 0, -50, 0, 55, r);
        room(m, Kind.HOPPER, 4, 0, -50, 0, 55, r);
        v = best(m, o);
        check(v != null && v.confidence >= 0.97 && v.type == Type.STASH && v.ungriefed > 0.8, "big stash with shulkers: " + desc(v));

        m = new HashMap<>();
        at(m, 70, 3).spawners.add("minecraft:iron_golem@70,-40,3##50");
        v = best(m, o);
        check(v != null && v.confidence >= FLAG && v.type == Type.SPAWNERS, "an iron golem spawner deep underground: " + desc(v));
        m = new HashMap<>();
        for (int i = 0; i < 4; i++) at(m, 48 + i, 5).spawners.add("minecraft:skeleton@" + (48 + i) + ",-30,5##40");
        room(m, Kind.HOPPER, 6, 50, -31, 5, 40, r);
        room(m, Kind.CHEST, 2, 50, -31, 5, 40, r);
        v = best(m, o);
        check(v != null && v.confidence >= 0.97 && v.type == Type.SPAWNERS, "stacked skeleton spawners with hoppers: " + desc(v));
        m = new HashMap<>();
        at(m, 20, 20).spawners.add("minecraft:skeleton@20,-45,20##50");
        room(m, Kind.HOPPER, 1, 20, -46, 20, 50, r);
        room(m, Kind.CHEST, 1, 20, -46, 20, 50, r);
        v = best(m, o);
        check(v != null && v.confidence >= FLAG && v.type == Type.SPAWNERS, "a skeleton spawner far from any dungeon, with a hopper and chest: " + desc(v));

        m = new HashMap<>();
        room(m, Kind.BED, 4, 0, -40, 0, 50, r); room(m, Kind.CHEST, 6, 0, -40, 0, 50, r); room(m, Kind.CHEST_DOUBLE, 2, 0, -40, 0, 50, r);
        room(m, Kind.FURNACE, 2, 0, -40, 0, 50, r); room(m, Kind.FURNACE_LIT, 1, 0, -40, 0, 50, r); room(m, Kind.ENCHANTING_TABLE, 1, 0, -40, 0, 50, r);
        room(m, Kind.BOOKSHELF, 15, 0, -40, 0, 50, r); room(m, Kind.ANVIL, 1, 0, -40, 0, 50, r); room(m, Kind.TORCH, 20, 0, -40, 0, 50, r);
        room(m, Kind.CRAFTING_TABLE, 1, 0, -40, 0, 50, r); room(m, Kind.ROTATED_DEEPSLATE, 30, 0, -40, 0, 50, r);
        v = best(m, o);
        check(v != null && v.confidence >= 0.97 && v.type == Type.BASE, "deepslate base: " + desc(v));

        m = new HashMap<>();
        room(m, Kind.VILLAGER, 12, 0, -20, 0, 40, r); room(m, Kind.WORKSTATION, 10, 0, -20, 0, 40, r); room(m, Kind.BED, 2, 0, -20, 0, 40, r);
        room(m, Kind.TORCH, 6, 0, -20, 0, 40, r);
        v = best(m, o);
        check(v != null && v.confidence >= FLAG && v.type == Type.TRADING_HALL, "trading hall: " + desc(v));

        m = new HashMap<>();
        room(m, Kind.NETHERITE_BLOCK, 2, 0, -59, 0, 63, r);
        v = best(m, o);
        check(v != null && v.confidence >= FLAG && v.type == Type.VALUABLES && !v.rare.isEmpty(), "netherite blocks hidden deep: " + desc(v));

        m = new HashMap<>();
        room(m, Kind.BED, 3, 0, -45, 0, 50, r); room(m, Kind.CRAFTING_TABLE, 1, 0, -45, 0, 50, r); room(m, Kind.FURNACE, 3, 0, -45, 0, 50, r);
        room(m, Kind.ANVIL, 1, 0, -45, 0, 50, r); room(m, Kind.SIGN, 1, 0, -45, 0, 50, r);
        for (Facts f : m.values()) f.signs.add("griefed by xX");
        v = best(m, o);
        check(v != null && v.ungriefed < 0.2, "a griefed base reads as griefed: " + desc(v));

        // placed spawners at the surface still count: valuables aren't litter
        m = new HashMap<>();
        for (int i = 0; i < 4; i++) at(m, 300 + i, 5).spawners.add("minecraft:skeleton@" + (300 + i) + ",70,5##0");
        v = best(m, o);
        check(v != null && v.confidence >= FLAG && v.type == Type.SPAWNERS && v.surface, "four stacked spawners at the surface: " + desc(v));
        // a big base at the surface still counts (shown when surface finds are on)
        m = new HashMap<>();
        room(m, Kind.CHEST_DOUBLE, 10, 0, 70, 0, 0, r); room(m, Kind.SHULKER, 2, 0, 70, 0, 0, r); room(m, Kind.BED, 2, 0, 70, 0, 0, r);
        room(m, Kind.FURNACE_LIT, 2, 0, 70, 0, 0, r); room(m, Kind.ENCHANTING_TABLE, 1, 0, 70, 0, 0, r); room(m, Kind.ANVIL, 1, 0, 70, 0, 0, r);
        room(m, Kind.CONCRETE, 200, 0, 70, 0, 0, r);
        v = best(m, o);
        check(v != null && v.confidence >= FLAG && v.surface, "a big base at the surface: " + desc(v));

        // storage past what an ancient city holds is someone's
        m = new HashMap<>();
        Facts ac = at(m, 0, 0);
        put(ac, Kind.SIG_REINFORCED, 4, -51, 63);
        put(ac, Kind.CHEST, 40, -50, 63);
        v = best(m, o);
        check(v != null && v.confidence >= FLAG && v.type == Type.STASH, "40 chests in an ancient city (it holds about 30): " + desc(v));

        // the Nether and the End
        m = new HashMap<>();
        room(m, Kind.SHULKER, 3, 0, 125, 0, 2, r); room(m, Kind.ENDER_CHEST, 1, 0, 125, 0, 2, r);
        v = best(m, Dim.NETHER);
        check(v != null && v.confidence >= FLAG, "shulkers under the Nether roof: " + desc(v));
        m = new HashMap<>();
        Facts ec = at(m, 300, 300);
        put(ec, Kind.PURPUR, 200, 60, 0);
        room(m, Kind.SHULKER, 8, 300, 61, 300, 0, r);
        v = best(m, Dim.END);
        check(v != null && v.confidence >= FLAG && v.type == Type.STASH, "a shulker stash in an end city: " + desc(v));

        // ---- raided or not: what's left after a raid, and a whole base at bedrock level
        m = new HashMap<>();
        Facts lo = at(m, 0, 0);
        lo.add(Kind.ENDER_CHEST, 2, -58, 2, 63); lo.add(Kind.ENDER_CHEST, 9, -58, 3, 63); lo.add(Kind.ENCHANTING_TABLE, 5, -58, 8, 63);
        lo.add(Kind.ANVIL, 11, -58, 9, 63); lo.add(Kind.CRAFTING_TABLE, 3, -58, 11, 63); lo.add(Kind.FURNACE, 7, -58, 12, 63);
        for (int i = 0; i < 6; i++) lo.add(Kind.TORCH, 1 + 2 * i, -57, 6, 63);
        v = best(m, o);
        check(v != null && v.raided, "blast leftovers (ender chests, enchanting table, anvil, nothing else) read as raided: " + desc(v));

        m = new HashMap<>();
        Facts rb = at(m, 0, 0);
        for (int i = 0; i < 30; i++) rb.add(Kind.CONCRETE, (i % 5) * 3, -55 + (i / 25) * 2, ((i / 5) % 5) * 3, 63); // single blocks, nothing touching
        rb.add(Kind.BED, 1, -55, 1, 63); rb.add(Kind.FURNACE, 4, -55, 13, 63); rb.add(Kind.CRAFTING_TABLE, 13, -55, 2, 63); rb.add(Kind.CHEST, 8, -55, 8, 63);
        rb.add(Kind.BREWING_STAND, 10, -55, 10, 63);
        v = best(m, o);
        check(v != null && v.raided && v.griefSigns.contains("scattered rubble"), "a base blown to rubble reads as raided: " + desc(v));

        m = new HashMap<>();
        Facts bd = at(m, 0, 0);
        for (int i = 0; i < 12; i++) bd.add(Kind.CHEST_DOUBLE, i, -59, 4, 63);
        for (int i = 0; i < 2; i++) bd.add(Kind.SHULKER, i, -59, 6, 63);
        for (int i = 0; i < 3; i++) bd.add(Kind.FURNACE, i, -59, 9, 63);
        bd.add(Kind.CRAFTING_TABLE, 4, -59, 9, 63); bd.add(Kind.BED, 6, -59, 9, 63); bd.add(Kind.ENDER_CHEST, 8, -59, 9, 63);
        for (int x = 0; x < 14; x++) for (int y = 0; y < 3; y++) bd.add(Kind.CONCRETE, x, -59 + y, 3, 63); // a solid wall
        v = best(m, o);
        check(v != null && !v.raided && v.confidence >= 0.97 && v.reasons.stream().anyMatch(t -> t.startsWith("at bedrock level")) && v.ungriefed > 0.7,
                "an untouched base at bedrock level: high, not raided, says so: " + desc(v));
    }

    // ------------------------------------------------------------------ grouping

    static void grouping() {
        Random r = new Random(5);
        // two rooms of one base, about 10 blocks apart: one find
        Map<Long, Facts> m = new HashMap<>();
        room(m, Kind.CHEST_DOUBLE, 6, 0, -50, 0, 50, r);
        room(m, Kind.SHULKER, 2, 17, -50, 0, 50, r);
        int finds = 0;
        for (Spot s : BaseMath.spots(m, Map.of(), Dim.OVERWORLD)) if (reported(s)) finds++;
        check(finds == 1, "two rooms of one base come out as one find (" + finds + ")");
        // two stashes 60 blocks apart: two finds
        m = new HashMap<>();
        room(m, Kind.SHULKER, 3, 0, -50, 0, 50, r);
        room(m, Kind.SHULKER, 3, 60, -50, 0, 50, r);
        finds = 0;
        for (Spot s : BaseMath.spots(m, Map.of(), Dim.OVERWORLD)) if (reported(s)) finds++;
        check(finds == 2, "two stashes 60 blocks apart are two finds (" + finds + ")");
        // anti-xray: enclosed blocks only count when the chunk packet backs them
        check(BaseMath.visible(true, true, false) && !BaseMath.visible(true, false, false) && !BaseMath.visible(true, false, true) && BaseMath.visible(false, false, true)
                && !BaseMath.visible(false, false, false), "anti-xray fakes (not in the packet, or enclosed) are skipped");
        // spawners: the structure around them decides, even with the floor or webs gone
        java.util.EnumSet<BaseMath.Ctx> none = java.util.EnumSet.noneOf(BaseMath.Ctx.class);
        check(BaseMath.spawnerClass("minecraft:zombie", "fm", Dim.OVERWORLD, none) == BaseMath.SPAWNER_NATURAL
                && BaseMath.spawnerClass("minecraft:zombie", "", Dim.OVERWORLD, java.util.EnumSet.of(BaseMath.Ctx.DG)) == BaseMath.SPAWNER_NATURAL
                && BaseMath.spawnerClass("minecraft:cave_spider", "", Dim.OVERWORLD, java.util.EnumSet.of(BaseMath.Ctx.MS)) == BaseMath.SPAWNER_NATURAL
                && BaseMath.spawnerClass("minecraft:blaze", "", Dim.NETHER, java.util.EnumSet.of(BaseMath.Ctx.FO)) == BaseMath.SPAWNER_NATURAL,
                "dungeon, mineshaft and fortress spawners are natural (by their surroundings or their structure)");
        check(BaseMath.spawnerClass("minecraft:zombie", "", Dim.OVERWORLD, none) == BaseMath.SPAWNER_UNSURE
                && BaseMath.spawnerClass("minecraft:iron_golem", "fm", Dim.OVERWORLD, java.util.EnumSet.of(BaseMath.Ctx.DG)) == BaseMath.SPAWNER_PLACED
                && BaseMath.spawnerClass("minecraft:blaze", "", Dim.OVERWORLD, none) == BaseMath.SPAWNER_PLACED,
                "a dungeon mob with nothing around it is unsure; a mob nature never spawns there is placed");
    }

    // ------------------------------------------------------------------ time

    static void timeClues() {
        check(Math.abs(BaseMath.MIN_PER_BUD_STEP - 34.13) < 0.05, "one bud step every ~34 minutes (" + BaseMath.MIN_PER_BUD_STEP + ")");
        Random r = new Random(3);
        for (double hours : new double[]{1, 2, 3}) {
            double est = simulateGeode(r, hours);
            check(est > hours * 0.6 && est < hours * 1.5, "geode near a player " + hours + " h reads " + String.format("%.2f", est) + " h");
        }
        double six = simulateGeode(r, 6);
        check(six >= BaseMath.AMETHYST_CAP_HOURS - 1e-9 && BaseMath.hours(six).equals("4+ h"), "a fully grown geode reads 4+ h (" + BaseMath.hours(six) + ")");
        check(simulateGeode(r, 0) < 0, "a fresh geode reads no time");
        Facts k = chunk(0, 0);
        k.kelpTops = 30; k.kelpGrowable = 20; k.kelpGrown = 3; k.kelpAgeSum = 20 * 22;
        check(BaseMath.kelpHours(k) < 0, "fresh kelp reads no time");
        k.kelpGrown = 18; k.kelpAgeSum = 20 * 25 - 4;
        check(BaseMath.kelpHours(k) > 0.3, "topped-out kelp reads time (" + BaseMath.hours(BaseMath.kelpHours(k)) + ")");
        // a grown geode next to a stash puts the time on the stash
        Map<Long, Facts> m = new HashMap<>();
        room(m, Kind.SHULKER, 3, 40, -50, 40, 60, r);
        Facts g = at(m, 90, 90);
        g.budding = 40; g.buddingFree = 40; g.faces = 80; g.occupied = 78; g.stageSum = 300; g.budX = 90L * 40; g.budY = -30L * 40; g.budZ = 90L * 40;
        Verdict v = best(m, Dim.OVERWORLD);
        check(v != null && v.amethystHours > 0, "a stash 70 blocks from a grown geode gets its time: " + BaseMath.hours(v == null ? -1 : v.amethystHours));
    }

    static double simulateGeode(Random r, double hours) {
        Facts f = chunk(0, 0);
        double perFace = hours * 72000 * (3.0 / 4096) * (1 / 5.0) * (1 / 6.0);
        for (int b = 0; b < 40; b++) {
            int free = 1 + r.nextInt(3);
            int[] stage = new int[free];
            if (r.nextDouble() < 0.35) stage[0] = 1 + r.nextInt(4);
            for (int i = 0; i < free; i++) stage[i] = Math.min(4, stage[i] + poisson(r, perFace));
            f.budding++;
            f.buddingFree++;
            f.faces += free;
            for (int s : stage) {
                if (s > 0) f.occupied++;
                f.stageSum += s;
                if (s == 4) f.clusters++;
            }
        }
        return BaseMath.amethystHours(f);
    }

    static int poisson(Random r, double l) {
        double L = Math.exp(-l), p = 1;
        int k = 0;
        do {
            k++;
            p *= r.nextDouble();
        } while (p > L && k < 100);
        return k - 1;
    }

    static void keeping() {
        Facts f = chunk(0, 0); put(f, Kind.SUGAR_CANE, 20, 64, 0); put(f, Kind.KELP_TOP, 10, 40, 10);
        check(!f.worthKeeping(Dim.OVERWORLD), "a river bank with sugar cane isn't remembered");
        put(f, Kind.SUGAR_CANE, 4, -20, 40);
        check(f.worthKeeping(Dim.OVERWORLD), "sugar cane far underground is");
        Facts g = chunk(0, 0); put(g, Kind.SIG_RAIL, 6, -20, 40);
        check(g.worthKeeping(Dim.OVERWORLD), "a mineshaft's signature is (to judge its neighbours)");
        check(g.counts[BaseMath.SURFACE] == null, "bands with nothing in them take no memory");
        Facts big = chunk(0, 0); put(big, Kind.CONCRETE, 3000, -40, 40);
        check(big.nPoints < 700 && big.count(Kind.CONCRETE) == 3000, "a wall of 3,000 blocks keeps a sample (" + big.nPoints + " points) and the full count");
    }

    static void roundTrip() {
        Facts f = chunk(3, -7);
        put(f, Kind.SHULKER, 3, -50, 60);
        f.spawners.add("minecraft:zombie@1,2,3#fm#40");
        f.signs.add("Leo's | base; keep out");
        f.holograms.add("x12 Skeleton Spawner@1,4,3");
        f.faces = 12; f.occupied = 9; f.stageSum = 30;
        Facts g = Facts.fromLine(f.toLine());
        check(g != null && g.count(Kind.SHULKER) == 3 && g.nPoints == 3 && BaseMath.pDepth(g.points[0]) == 60 && BaseMath.pY(g.points[0]) == -50
                && g.spawners.size() == 1 && g.signs.get(0).startsWith("Leo's") && g.holograms.size() == 1 && g.faces == 12 && g.cx == 3 && g.cz == -7,
                "memory line round trip");
        check(Facts.fromLine("garbage") == null, "a bad line is skipped");
    }
}
