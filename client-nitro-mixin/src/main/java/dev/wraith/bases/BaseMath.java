package dev.wraith.bases;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Base Finder's judgement, as plain data (no game objects) so it can be checked offline against
 * every structure vanilla generates.
 * <p>
 * <b>What counts.</b> Every block (and a few entities) maps to a {@link Kind}. Each kind says, per
 * dimension, where nature can make it: nowhere (player-only: shulker boxes, ender chests in the
 * Overworld, lit furnaces, anvils, beacons, double chests outside woodland mansions...), anywhere
 * (never evidence), near the surface only (sugar cane, bee nests), or only inside particular
 * structures. That table was built from Mojang's own 1.21.4 structure files (all 1,201 of them:
 * villages, ancient cities, trial chambers, bastions, end cities...), the worldgen processors that
 * swap blocks into them, and the structures the game builds in code (mineshafts, strongholds,
 * dungeons, temples, fortresses, monuments).
 * <p>
 * <b>Structures.</b> Signature blocks around a spot (tuff bricks and waxed copper for a trial
 * chamber, reinforced deepslate for an ancient city, end portal frames for a stronghold, rails and
 * cobwebs for a mineshaft, mossy cobblestone for a dungeon, a bell for a village...) mark which
 * structures are there. A kind those structures can contain only counts past what such a structure
 * holds, so a village's beds or an ancient city's chests never count, but forty chests in a
 * "village" still do.
 * <p>
 * <b>Confidence.</b> Evidence adds up with a cap per kind (so a pile of one thing can't fake a
 * base) and a bonus for variety. A spot is only ever reported with high confidence if at least one
 * piece of evidence is <i>decisive</i>: something nature never makes there. Torches in a cave,
 * a few cobbled deepslate or a lone chest can't reach it however many there are.
 * <p>
 * <b>Time clues.</b> Some blocks only change when a player is near: random ticks (which grow
 * amethyst and kelp) run only in chunks within 128 blocks of a player. A geode whose free faces
 * are nearly all covered in grown clusters had someone within 128 blocks for hours; the growth
 * rates give an estimate.
 */
public final class BaseMath {
    private BaseMath() {}

    // ------------------------------------------------------------------ places

    public enum Dim {
        OVERWORLD, NETHER, END;

        public static Dim of(String id) {
            if (id == null) return OVERWORLD;
            if (id.endsWith("the_nether")) return NETHER;
            if (id.endsWith("the_end")) return END;
            return OVERWORLD;
        }
    }

    /** Height bands: below 0 (deepslate), 0 to 49 (caves, ocean floors), 50 and up (the surface). */
    public static final int DEEP = 0, MID = 1, SURFACE = 2, BANDS = 3;

    public static int band(int y) { return y < 0 ? DEEP : y < 50 ? MID : SURFACE; }

    /** Structures nature builds, and how much of one kind of thing each can hold before more of it means a player. */
    public enum Ctx {
        TR("trial chamber", 40), AC("ancient city", 30), SH("stronghold", 10), MS("mineshaft", 6), DG("dungeon", 6),
        VI("village", 10), IG("igloo", 2), MA("woodland mansion", 120), OP("pillager outpost", 4), RP("ruined portal", 3),
        TU("trail ruins", 8), DT("desert temple", 8), JT("jungle temple", 6), SW("swamp hut", 2), OM("ocean monument", 40),
        OR("ocean ruin", 4), FO("nether fortress", 12), BA("bastion", 24), EC("end city", 16), EX("the End's centre", 8);

        public final String label;
        public final int allowance;

        Ctx(String label, int allowance) {
            this.label = label;
            this.allowance = allowance;
        }
    }

    public enum Group {
        STORAGE("storage"), UTILITY("furniture"), LIGHT("lights"), REDSTONE("redstone"), VALUABLE("valuables"),
        BUILD("building"), FARM("farming"), PORTAL("portals"), SPAWNER("spawners"), DECOR("decorations"),
        PRESENCE("pets and named mobs"), GRIEF("grief"), SIGNATURE("structure"), ANALYSIS("analysis");

        public final String label;

        Group(String label) { this.label = label; }
    }

    /** Where nature makes a kind in one dimension. */
    static final class Spec {
        final boolean anywhere;
        final int bands; // bit per band where it's natural regardless of structures
        final EnumSet<Ctx> ctx;

        Spec(String s) {
            boolean any = false;
            int b = 0;
            EnumSet<Ctx> c = EnumSet.noneOf(Ctx.class);
            for (String t : s.split(",")) {
                t = t.trim();
                if (t.isEmpty() || t.equals("-")) continue;
                if (t.equals("*")) any = true;
                else if (t.equals("S")) b |= 1 << SURFACE;
                else if (t.equals("M")) b |= 1 << MID;
                else if (t.equals("D")) b |= 1 << DEEP;
                else c.add(Ctx.valueOf(t));
            }
            anywhere = any;
            bands = b;
            ctx = c;
        }
    }

    // decisive modes
    private static final int NEVER = 0, ALWAYS = 1, BELOW = -1;

    /**
     * Every kind of trace. {@code w}: points each; {@code cap}: the most points a spot gets from it;
     * {@code dec}: decisive (ALWAYS), decisive when it's below the surface band (BELOW, or -n: n
     * of them below it), decisive from that many on anywhere (n > 1), or never (NEVER). Anything a
     * surface structure makes (villages, mansions, outposts, igloos) is only decisive below the
     * surface, so a lone village house or mansion room can never be reported by itself. Then where
     * nature makes it: Overworld, Nether, End.
     */
    public enum Kind {
        // storage
        SHULKER("shulker box", "shulker boxes", Group.STORAGE, 10, 200, ALWAYS, "-", "-", "-"),
        ENDER_CHEST("ender chest", "ender chests", Group.STORAGE, 8, 40, ALWAYS, "-", "-", "EC"),
        CHEST("chest", "chests", Group.STORAGE, 1.2, 40, -4, "TR,AC,SH,DG,VI,IG,MA,OP,RP,OR,DT,JT,MS", "FO,BA,RP", "EC"),
        CHEST_DOUBLE("double chest", "double chests", Group.STORAGE, 4, 80, BELOW, "MA", "BA", "EC"),
        TRAPPED_CHEST("trapped chest", "trapped chests", Group.STORAGE, 2.5, 30, BELOW, "MA", "-", "-"),
        BARREL("barrel", "barrels", Group.STORAGE, 1.5, 40, BELOW, "TR,VI", "-", "-"),
        HIDDEN_STORAGE("storage hidden by anti-xray", "storage blocks hidden by anti-xray", Group.STORAGE, 2.0, 30, BELOW, "-", "-", "-"),
        // furniture
        FURNACE("furnace", "furnaces", Group.UTILITY, 1.2, 12, BELOW, "VI,IG,TU,AC", "-", "-"),
        FURNACE_LIT("lit furnace", "lit furnaces", Group.UTILITY, 5, 20, ALWAYS, "-", "-", "-"),
        CRAFTING_TABLE("crafting table", "crafting tables", Group.UTILITY, 1.2, 4, BELOW, "IG,OP,TU,TR,VI,SW", "-", "-"),
        ANVIL("anvil", "anvils", Group.UTILITY, 5, 15, ALWAYS, "-", "-", "-"),
        ANVIL_DAMAGED("damaged anvil", "damaged anvils", Group.UTILITY, 2, 6, BELOW, "TU,MA", "-", "-"),
        ENCHANTING_TABLE("enchanting table", "enchanting tables", Group.UTILITY, 6, 12, ALWAYS, "-", "-", "-"),
        BREWING_STAND("brewing stand", "brewing stands", Group.UTILITY, 3, 9, BELOW, "IG,VI", "-", "EC"),
        BED("bed", "beds", Group.UTILITY, 2, 10, BELOW, "VI,IG,TR", "-", "-"),
        RESPAWN_ANCHOR("respawn anchor", "respawn anchors", Group.UTILITY, 6, 12, ALWAYS, "-", "-", "-"),
        LODESTONE("lodestone", "lodestones", Group.UTILITY, 5, 10, ALWAYS, "-", "-", "-"),
        CONDUIT("conduit", "conduits", Group.UTILITY, 8, 16, ALWAYS, "-", "-", "-"),
        JUKEBOX("jukebox", "jukeboxes", Group.UTILITY, 4, 8, ALWAYS, "-", "-", "-"),
        NOTE_BLOCK("note block", "note blocks", Group.UTILITY, 1.5, 6, ALWAYS, "AC", "-", "-"),
        LECTERN("lectern", "lecterns", Group.UTILITY, 2, 6, BELOW, "VI,AC", "-", "-"),
        CHISELED_BOOKSHELF("chiseled bookshelf", "chiseled bookshelves", Group.UTILITY, 3, 9, ALWAYS, "-", "-", "-"),
        BOOKSHELF("bookshelf", "bookshelves", Group.UTILITY, 0.4, 6, NEVER, "VI,MA,SH", "-", "-"),
        WORKSTATION("workstation", "workstations", Group.UTILITY, 1.2, 8, BELOW, "VI,TU", "-", "-"),
        CAULDRON("cauldron", "cauldrons", Group.UTILITY, 0.8, 3, NEVER, "VI,MA,IG,SW,TU", "-", "-"),
        BELL("bell", "bells", Group.UTILITY, 1.5, 3, NEVER, "VI", "-", "-"),
        CRAFTER("crafter", "crafters", Group.REDSTONE, 5, 10, ALWAYS, "-", "-", "-"),
        SIGN("sign", "signs", Group.DECOR, 3, 15, ALWAYS, "-", "-", "-"),
        SIGN_WALL("wall sign", "wall signs", Group.DECOR, 3, 12, BELOW, "IG,VI", "-", "-"),
        BANNER("banner", "banners", Group.DECOR, 3, 12, ALWAYS, "-", "-", "-"),
        BANNER_WALL("wall banner", "wall banners", Group.DECOR, 2.5, 10, BELOW, "OP,MA,VI", "-", "EC"),
        HEAD_PLAYER("player head", "player heads", Group.DECOR, 4, 12, ALWAYS, "-", "-", "-"),
        HEAD_MOB("mob head", "mob heads", Group.DECOR, 2, 8, ALWAYS, "-", "-", "-"),
        HEAD_SKELETON("skeleton skull", "skeleton skulls", Group.DECOR, 2, 8, NEVER, "AC", "-", "-"),
        HEAD_DRAGON("dragon head", "dragon heads", Group.DECOR, 4, 8, ALWAYS, "-", "-", "EC"),
        // lights
        TORCH("torch", "torches", Group.LIGHT, 0.3, 3, NEVER, "VI,SH,AC,MA,OP,IG", "-", "EX"),
        SOUL_TORCH("soul torch", "soul torches", Group.LIGHT, 1, 4, NEVER, "-", "-", "-"),
        LANTERN("lantern", "lanterns", Group.LIGHT, 0.8, 4, NEVER, "VI", "BA", "-"),
        SOUL_LANTERN("soul lantern", "soul lanterns", Group.LIGHT, 1, 4, NEVER, "AC", "-", "-"),
        GLOWSTONE("glowstone", "glowstone", Group.LIGHT, 1.2, 6, NEVER, "-", "*", "-"),
        SEA_LANTERN("sea lantern", "sea lanterns", Group.LIGHT, 1.2, 6, NEVER, "OM,OR", "-", "-"),
        SEA_LANTERN_WET("sea lantern", "sea lanterns", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        JACK_O_LANTERN("jack o'lantern", "jack o'lanterns", Group.LIGHT, 1, 4, NEVER, "VI", "-", "-"),
        SHROOMLIGHT("shroomlight", "shroomlights", Group.LIGHT, 1, 4, NEVER, "-", "*", "-"),
        FROGLIGHT("froglight", "froglights", Group.LIGHT, 1.5, 6, NEVER, "-", "-", "-"),
        END_ROD("end rod", "end rods", Group.LIGHT, 1, 6, NEVER, "-", "-", "EC"),
        REDSTONE_LAMP("redstone lamp", "redstone lamps", Group.LIGHT, 1, 6, NEVER, "AC", "-", "-"),
        CANDLE("candle", "candles", Group.LIGHT, 0.8, 4, NEVER, "-", "-", "-"),
        CANDLE_PLAIN("candle", "candles", Group.LIGHT, 0.5, 3, NEVER, "AC,TR", "-", "-"),
        CAMPFIRE("campfire", "campfires", Group.LIGHT, 0.8, 3, NEVER, "VI,AC,TU", "-", "-"),
        SOUL_CAMPFIRE("soul campfire", "soul campfires", Group.LIGHT, 1.5, 4, NEVER, "-", "-", "-"),
        COPPER_BULB("copper bulb", "copper bulbs", Group.LIGHT, 1, 4, NEVER, "-", "-", "-"),
        LIGHT_BLOCK("light block", "light blocks", Group.LIGHT, 1, 4, NEVER, "-", "-", "-"),
        // redstone
        HOPPER("hopper", "hoppers", Group.REDSTONE, 3, 30, ALWAYS, "TR", "-", "-"),
        DROPPER("dropper", "droppers", Group.REDSTONE, 2.5, 15, ALWAYS, "-", "-", "-"),
        OBSERVER("observer", "observers", Group.REDSTONE, 2.5, 20, ALWAYS, "-", "-", "-"),
        PISTON("piston", "pistons", Group.REDSTONE, 2, 16, ALWAYS, "-", "-", "-"),
        STICKY_PISTON("sticky piston", "sticky pistons", Group.REDSTONE, 2, 16, ALWAYS, "AC,JT", "-", "-"),
        DISPENSER("dispenser", "dispensers", Group.REDSTONE, 1.5, 10, ALWAYS, "TR,JT", "-", "-"),
        COMPARATOR("comparator", "comparators", Group.REDSTONE, 2, 10, ALWAYS, "AC", "-", "-"),
        REPEATER("repeater", "repeaters", Group.REDSTONE, 0.8, 6, NEVER, "AC,JT", "-", "-"),
        DAYLIGHT_DETECTOR("daylight detector", "daylight detectors", Group.REDSTONE, 2, 6, ALWAYS, "-", "-", "-"),
        TARGET("target", "targets", Group.REDSTONE, 1, 4, NEVER, "AC", "-", "-"),
        SLIME_HONEY("slime or honey block", "slime and honey blocks", Group.REDSTONE, 1.5, 10, ALWAYS, "-", "-", "-"),
        REDSTONE_BLOCK("redstone block", "redstone blocks", Group.REDSTONE, 1.5, 6, NEVER, "AC", "-", "-"),
        TNT("TNT", "TNT", Group.REDSTONE, 1.2, 15, 8, "DT,MA", "-", "-"),
        POWERED_RAIL("powered rail", "powered rails", Group.REDSTONE, 1, 10, ALWAYS, "-", "-", "-"),
        SCAFFOLDING("scaffolding", "scaffolding", Group.BUILD, 0.8, 4, 4, "-", "-", "-"),
        LIGHTNING_ROD("lightning rod", "lightning rods", Group.BUILD, 1, 3, NEVER, "-", "-", "-"),
        // valuables
        BEACON("beacon", "beacons", Group.VALUABLE, 12, 36, ALWAYS, "-", "-", "-"),
        NETHERITE_BLOCK("netherite block", "netherite blocks", Group.VALUABLE, 12, 60, ALWAYS, "-", "-", "-"),
        DIAMOND_BLOCK("diamond block", "diamond blocks", Group.VALUABLE, 10, 60, BELOW, "MA", "-", "-"),
        EMERALD_BLOCK("emerald block", "emerald blocks", Group.VALUABLE, 8, 40, ALWAYS, "-", "-", "-"),
        IRON_BLOCK("iron block", "iron blocks", Group.VALUABLE, 3, 30, ALWAYS, "-", "-", "-"),
        GOLD_BLOCK("gold block", "gold blocks", Group.VALUABLE, 3, 30, ALWAYS, "RP,OM", "BA,RP", "-"),
        LAPIS_BLOCK("lapis block", "lapis blocks", Group.VALUABLE, 1.5, 10, NEVER, "MA", "-", "-"),
        ANCIENT_DEBRIS("ancient debris", "ancient debris", Group.VALUABLE, 6, 30, ALWAYS, "-", "*", "-"),
        RAW_GOLD_BLOCK("raw gold block", "raw gold blocks", Group.VALUABLE, 2, 10, ALWAYS, "-", "-", "-"),
        DRAGON_EGG("dragon egg", "dragon eggs", Group.VALUABLE, 15, 15, ALWAYS, "-", "-", "EX"),
        HEAVY_CORE("heavy core", "heavy cores", Group.VALUABLE, 5, 10, ALWAYS, "-", "-", "-"),
        // building
        CONCRETE("concrete", "concrete", Group.BUILD, 0.25, 6, 24, "-", "-", "-"),
        CONCRETE_COMMON("concrete", "concrete", Group.BUILD, 0.25, 4, 40, "TR", "-", "-"),
        CONCRETE_POWDER("concrete powder", "concrete powder", Group.BUILD, 0.25, 4, 16, "-", "-", "-"),
        STAINED_GLASS("stained glass", "stained glass", Group.BUILD, 0.2, 4, 24, "-", "-", "-"),
        GLASS("glass", "glass", Group.BUILD, 0.1, 3, NEVER, "AC,MA,VI,TR,TU,S", "-", "EC"),
        WOOL_RARE("wool", "wool", Group.BUILD, 0.2, 3, 24, "-", "-", "-"),
        QUARTZ("quartz block", "quartz blocks", Group.BUILD, 0.25, 6, 24, "-", "BA", "-"),
        NETHER_BRICKS("nether bricks", "nether bricks", Group.BUILD, 0.2, 5, 32, "-", "FO", "-"),
        PURPUR("purpur", "purpur", Group.BUILD, 0.2, 5, 32, "-", "-", "EC"),
        END_STONE("end stone", "end stone", Group.BUILD, 0.1, 3, 64, "-", "-", "*"),
        BLACKSTONE("blackstone", "blackstone", Group.BUILD, 0.1, 3, 64, "RP", "*", "-"),
        PRISMARINE("prismarine", "prismarine", Group.BUILD, 0.1, 3, 64, "OM", "-", "-"),
        ROTATED_DEEPSLATE("rotated deepslate", "rotated deepslate", Group.BUILD, 0.4, 6, 12, "AC", "-", "-"),
        DEEPSLATE_HIGH("deepslate above the deepslate layer", "deepslate above the deepslate layer", Group.BUILD, 0.15, 3, 32, "AC", "-", "-"),
        COBBLED_DEEPSLATE("cobbled deepslate", "cobbled deepslate", Group.BUILD, 0.05, 2, NEVER, "AC,TR", "-", "-"),
        DEEPSLATE_FANCY("polished deepslate", "polished deepslate", Group.BUILD, 0.25, 6, -16, "AC", "-", "-"),
        GLAZED_TERRACOTTA("glazed terracotta", "glazed terracotta", Group.BUILD, 0.2, 4, 24, "-", "-", "-"),
        SOUL_SAND("soul sand", "soul sand", Group.BUILD, 0.3, 3, NEVER, "AC", "*", "-"),
        BUBBLE_UP("bubble elevator", "bubble elevators", Group.BUILD, 0.3, 6, 3, "-", "-", "-"),
        NETHERRACK("netherrack", "netherrack", Group.GRIEF, 0.05, 2, NEVER, "RP", "*", "-"),
        FIRE("fire", "fire", Group.GRIEF, 0.5, 2, NEVER, "-", "*", "-"),
        // portals
        NETHER_PORTAL("lit portal block", "lit portal blocks", Group.PORTAL, 1.5, 12, ALWAYS, "-", "-", "-"),
        END_PORTAL("activated end portal block", "activated end portal blocks", Group.PORTAL, 3, 6, ALWAYS, "-", "-", "EX"),
        // farming
        FARMLAND("farmland", "farmland", Group.FARM, 0.2, 6, -8, "VI,MA", "-", "-"),
        CROP("crop", "crops", Group.FARM, 0.15, 6, -16, "VI,MA", "-", "-"),
        STEM("melon or pumpkin stem", "melon and pumpkin stems", Group.FARM, 0.4, 6, -4, "VI,MA", "-", "-"),
        NETHER_WART("nether wart", "nether wart", Group.FARM, 0.4, 6, 8, "-", "FO,BA", "-"),
        SUGAR_CANE("sugar cane", "sugar cane", Group.FARM, 0.2, 4, 24, "S", "-", "-"),
        CACTUS("cactus", "cacti", Group.FARM, 0.2, 4, 24, "S,TR,VI", "-", "-"),
        BAMBOO("bamboo", "bamboo", Group.FARM, 0.15, 4, 32, "S", "-", "-"),
        BEEHIVE("beehive", "beehives", Group.FARM, 3, 12, ALWAYS, "-", "-", "-"),
        BEE_NEST("bee nest", "bee nests", Group.FARM, 2, 8, ALWAYS, "S", "-", "-"),
        HAY("hay bale", "hay bales", Group.FARM, 0.2, 3, NEVER, "VI,OP,S", "-", "-"),
        CHORUS("chorus plant", "chorus plants", Group.FARM, 0.5, 4, 8, "-", "-", "*"),
        // entities
        FRAME_FILLED("item frame with an item", "item frames with items", Group.DECOR, 3, 30, ALWAYS, "-", "-", "EC"),
        FRAME_EMPTY("empty item frame", "empty item frames", Group.DECOR, 2, 20, ALWAYS, "-", "-", "EC"),
        ARMOR_STAND("armor stand", "armor stands", Group.DECOR, 2.5, 15, ALWAYS, "VI", "-", "-"),
        PAINTING("painting", "paintings", Group.DECOR, 2.5, 15, ALWAYS, "-", "-", "-"),
        MINECART("minecart", "minecarts", Group.REDSTONE, 1.5, 10, ALWAYS, "-", "-", "-"),
        BOAT("boat", "boats", Group.DECOR, 1, 5, NEVER, "-", "-", "-"),
        END_CRYSTAL("end crystal", "end crystals", Group.DECOR, 2, 10, ALWAYS, "-", "-", "*"),
        VILLAGER("villager", "villagers", Group.PRESENCE, 0.6, 12, 6, "VI,IG,S", "-", "-"),
        TAMED("tamed animal", "tamed animals", Group.PRESENCE, 3, 12, ALWAYS, "-", "-", "-"),
        NAMED("named mob", "named mobs", Group.PRESENCE, 2, 10, ALWAYS, "-", "-", "-"),
        LEASH("lead knot", "lead knots", Group.PRESENCE, 1.5, 6, ALWAYS, "-", "-", "-"),
        ITEM_DEEP("dropped item", "dropped items", Group.PRESENCE, 0.1, 1, NEVER, "-", "-", "-"),
        // structure signatures (no points of their own)
        SIG_TUFF("tuff bricks", "tuff bricks", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_WAXED_COPPER("waxed copper", "waxed copper", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_TRIAL("trial spawner", "trial spawners", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_REINFORCED("reinforced deepslate", "reinforced deepslate", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_SCULK("sculk sensor", "sculk sensors", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_PORTAL_FRAME("end portal frame", "end portal frames", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_INFESTED_BRICKS("infested stone bricks", "infested stone bricks", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_STONE_BRICKS("stone bricks", "stone bricks", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_IRON_BARS("iron bars", "iron bars", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_RAIL("rail", "rails", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_COBWEB("cobweb", "cobwebs", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_MINE_FENCE("oak fence", "oak fences", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_MOSSY_COBBLE("mossy cobblestone", "mossy cobblestone", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_DIRT_PATH("dirt path", "dirt paths", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_DARK_OAK("dark oak planks", "dark oak planks", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_CRYING_OBSIDIAN("crying obsidian", "crying obsidian", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_OBSIDIAN("obsidian", "obsidian", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_SUSPICIOUS("suspicious sand or gravel", "suspicious sand and gravel", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_MUD_BRICKS("mud bricks", "mud bricks", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_CHISELED_SANDSTONE("chiseled sandstone", "chiseled sandstone", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_TRIPWIRE_HOOK("tripwire hook", "tripwire hooks", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_POTTED_MUSHROOM("potted red mushroom", "potted red mushrooms", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        SIG_BLACKSTONE_FANCY("polished blackstone bricks", "polished blackstone bricks", Group.SIGNATURE, 0, 0, NEVER, "*", "*", "*"),
        // spawners, sorted by what's around them (see spawnerClass)
        SPAWNER_PLACED("placed spawner", "placed spawners", Group.VALUABLE, 12, 120, ALWAYS, "-", "-", "-"),
        SPAWNER_UNSURE("spawner outside any dungeon", "spawners outside any dungeon", Group.VALUABLE, 6, 60, ALWAYS, "-", "-", "-"),
        SPAWNER_NATURAL("natural spawner", "natural spawners", Group.ANALYSIS, 0, 0, NEVER, "*", "*", "*"),
        // looked at more closely by the scanner
        BUDDING_AMETHYST("budding amethyst", "budding amethyst", Group.ANALYSIS, 0, 0, NEVER, "*", "*", "*"),
        AMETHYST_BUD("amethyst bud", "amethyst buds", Group.ANALYSIS, 0, 0, NEVER, "*", "*", "*"),
        KELP_TOP("kelp", "kelp", Group.ANALYSIS, 0, 0, NEVER, "*", "*", "*"),
        DEEPSLATE_PLAIN("deepslate", "deepslate", Group.ANALYSIS, 0, 0, NEVER, "*", "*", "*"),
        SPAWNER("spawner", "spawners", Group.ANALYSIS, 0, 0, NEVER, "*", "*", "*");

        public final String label, plural;
        public final Group group;
        public final double w, cap;
        public final int dec;
        final Spec[] spec;

        Kind(String label, String plural, Group group, double w, double cap, int dec, String ow, String nether, String end) {
            this.label = label;
            this.plural = plural;
            this.group = group;
            this.w = w;
            this.cap = cap;
            this.dec = dec;
            this.spec = new Spec[]{new Spec(ow), new Spec(nether), new Spec(end)};
        }

        public String count(int n) { return n + " " + (n == 1 ? label : plural); }

        /** Whether this kind is a trace at all (points of its own). */
        public boolean evidence() { return w > 0; }
    }

    public static final Kind[] KINDS = Kind.values();
    public static final int K = KINDS.length;

    // ------------------------------------------------------------------ which kind a block is

    /**
     * The kind of block {@code id} ("minecraft:chest" or "chest") with block state properties
     * {@code prop} (name to value, null when absent), or null if it isn't one Base Finder looks at.
     */
    public static Kind kindOf(String id, Function<String, String> prop) {
        String n = id.startsWith("minecraft:") ? id.substring(10) : id;
        if (n.endsWith("shulker_box")) return Kind.SHULKER;
        switch (n) {
            case "ender_chest": return Kind.ENDER_CHEST;
            case "chest": {
                String t = prop.apply("type");
                return "left".equals(t) ? Kind.CHEST_DOUBLE : "right".equals(t) ? null : Kind.CHEST; // a double chest counts once
            }
            case "trapped_chest": return Kind.TRAPPED_CHEST;
            case "barrel": return Kind.BARREL;
            case "furnace": case "smoker": case "blast_furnace": return "true".equals(prop.apply("lit")) ? Kind.FURNACE_LIT : Kind.FURNACE;
            case "crafting_table": return Kind.CRAFTING_TABLE;
            case "anvil": case "chipped_anvil": return Kind.ANVIL;
            case "damaged_anvil": return Kind.ANVIL_DAMAGED;
            case "enchanting_table": return Kind.ENCHANTING_TABLE;
            case "brewing_stand": return Kind.BREWING_STAND;
            case "respawn_anchor": return Kind.RESPAWN_ANCHOR;
            case "lodestone": return Kind.LODESTONE;
            case "conduit": return Kind.CONDUIT;
            case "jukebox": return Kind.JUKEBOX;
            case "note_block": return Kind.NOTE_BLOCK;
            case "lectern": return Kind.LECTERN;
            case "chiseled_bookshelf": return Kind.CHISELED_BOOKSHELF;
            case "bookshelf": return Kind.BOOKSHELF;
            case "smithing_table": case "grindstone": case "stonecutter": case "loom": case "cartography_table":
            case "fletching_table": case "composter": return Kind.WORKSTATION;
            case "cauldron": case "water_cauldron": case "lava_cauldron": case "powder_snow_cauldron": return Kind.CAULDRON;
            case "bell": return Kind.BELL;
            case "crafter": return Kind.CRAFTER;
            case "player_head": case "player_wall_head": return Kind.HEAD_PLAYER;
            case "skeleton_skull": case "skeleton_wall_skull": return Kind.HEAD_SKELETON;
            case "dragon_head": case "dragon_wall_head": return Kind.HEAD_DRAGON;
            case "zombie_head": case "zombie_wall_head": case "creeper_head": case "creeper_wall_head": case "piglin_head":
            case "piglin_wall_head": case "wither_skeleton_skull": case "wither_skeleton_wall_skull": return Kind.HEAD_MOB;
            case "torch": case "wall_torch": return Kind.TORCH;
            case "soul_torch": case "soul_wall_torch": return Kind.SOUL_TORCH;
            case "lantern": return Kind.LANTERN;
            case "soul_lantern": return Kind.SOUL_LANTERN;
            case "glowstone": return Kind.GLOWSTONE;
            case "sea_lantern": return Kind.SEA_LANTERN;
            case "jack_o_lantern": return Kind.JACK_O_LANTERN;
            case "shroomlight": return Kind.SHROOMLIGHT;
            case "ochre_froglight": case "verdant_froglight": case "pearlescent_froglight": return Kind.FROGLIGHT;
            case "end_rod": return Kind.END_ROD;
            case "redstone_lamp": return Kind.REDSTONE_LAMP;
            case "candle": case "white_candle": case "red_candle": return Kind.CANDLE_PLAIN;
            case "campfire": return Kind.CAMPFIRE;
            case "soul_campfire": return Kind.SOUL_CAMPFIRE;
            case "copper_bulb": case "exposed_copper_bulb": case "weathered_copper_bulb": case "oxidized_copper_bulb": return Kind.COPPER_BULB;
            case "light": return Kind.LIGHT_BLOCK;
            case "hopper": return Kind.HOPPER;
            case "dropper": return Kind.DROPPER;
            case "observer": return Kind.OBSERVER;
            case "piston": return Kind.PISTON;
            case "sticky_piston": return Kind.STICKY_PISTON;
            case "dispenser": return Kind.DISPENSER;
            case "comparator": return Kind.COMPARATOR;
            case "repeater": return Kind.REPEATER;
            case "daylight_detector": return Kind.DAYLIGHT_DETECTOR;
            case "target": return Kind.TARGET;
            case "slime_block": case "honey_block": return Kind.SLIME_HONEY;
            case "redstone_block": return Kind.REDSTONE_BLOCK;
            case "tnt": return Kind.TNT;
            case "powered_rail": case "detector_rail": case "activator_rail": return Kind.POWERED_RAIL;
            case "scaffolding": return Kind.SCAFFOLDING;
            case "lightning_rod": return Kind.LIGHTNING_ROD;
            case "beacon": return Kind.BEACON;
            case "netherite_block": return Kind.NETHERITE_BLOCK;
            case "diamond_block": return Kind.DIAMOND_BLOCK;
            case "emerald_block": return Kind.EMERALD_BLOCK;
            case "iron_block": return Kind.IRON_BLOCK;
            case "gold_block": return Kind.GOLD_BLOCK;
            case "lapis_block": return Kind.LAPIS_BLOCK;
            case "ancient_debris": return Kind.ANCIENT_DEBRIS;
            case "raw_gold_block": return Kind.RAW_GOLD_BLOCK;
            case "dragon_egg": return Kind.DRAGON_EGG;
            case "heavy_core": return Kind.HEAVY_CORE;
            case "red_concrete": case "white_concrete": return Kind.CONCRETE_COMMON;
            case "glass": case "glass_pane": case "white_stained_glass": case "black_stained_glass": case "brown_stained_glass":
            case "light_gray_stained_glass": case "magenta_stained_glass": case "white_stained_glass_pane":
            case "orange_stained_glass_pane": case "yellow_stained_glass_pane": return Kind.GLASS;
            case "magenta_wool": case "pink_wool": case "purple_wool": return Kind.WOOL_RARE;
            case "quartz_block": case "chiseled_quartz_block": case "quartz_pillar": case "quartz_bricks": case "smooth_quartz":
            case "quartz_slab": case "quartz_stairs": case "smooth_quartz_slab": case "smooth_quartz_stairs": return Kind.QUARTZ;
            case "nether_bricks": case "red_nether_bricks": case "chiseled_nether_bricks": case "cracked_nether_bricks":
            case "nether_brick_slab": case "nether_brick_stairs": case "nether_brick_wall": case "nether_brick_fence":
            case "red_nether_brick_slab": case "red_nether_brick_stairs": case "red_nether_brick_wall": return Kind.NETHER_BRICKS;
            case "purpur_block": case "purpur_pillar": case "purpur_slab": case "purpur_stairs": case "end_stone_bricks":
            case "end_stone_brick_slab": case "end_stone_brick_stairs": case "end_stone_brick_wall": return Kind.PURPUR;
            case "end_stone": return Kind.END_STONE;
            case "blackstone": case "blackstone_slab": case "blackstone_stairs": case "blackstone_wall": case "polished_blackstone":
            case "polished_blackstone_slab": case "polished_blackstone_stairs": case "polished_blackstone_wall":
            case "chiseled_polished_blackstone": return Kind.BLACKSTONE;
            case "polished_blackstone_bricks": case "cracked_polished_blackstone_bricks": case "polished_blackstone_brick_slab":
            case "polished_blackstone_brick_stairs": case "polished_blackstone_brick_wall": case "gilded_blackstone":
                return Kind.SIG_BLACKSTONE_FANCY;
            case "prismarine": case "prismarine_bricks": case "dark_prismarine": case "prismarine_slab": case "prismarine_stairs":
            case "prismarine_brick_slab": case "prismarine_brick_stairs": case "dark_prismarine_slab": case "dark_prismarine_stairs":
            case "prismarine_wall": return Kind.PRISMARINE;
            case "deepslate": return "y".equals(prop.apply("axis")) || prop.apply("axis") == null ? Kind.DEEPSLATE_PLAIN : Kind.ROTATED_DEEPSLATE;
            case "cobbled_deepslate": case "cobbled_deepslate_slab": case "cobbled_deepslate_stairs": case "cobbled_deepslate_wall":
                return Kind.COBBLED_DEEPSLATE;
            case "polished_deepslate": case "deepslate_bricks": case "deepslate_tiles": case "chiseled_deepslate":
            case "cracked_deepslate_bricks": case "cracked_deepslate_tiles": case "polished_deepslate_slab":
            case "polished_deepslate_stairs": case "polished_deepslate_wall": case "deepslate_brick_slab": case "deepslate_brick_stairs":
            case "deepslate_brick_wall": case "deepslate_tile_slab": case "deepslate_tile_stairs": case "deepslate_tile_wall":
                return Kind.DEEPSLATE_FANCY;
            case "soul_sand": case "soul_soil": return Kind.SOUL_SAND;
            case "bubble_column": return "false".equals(prop.apply("drag")) ? Kind.BUBBLE_UP : null;
            case "netherrack": return Kind.NETHERRACK;
            case "fire": case "soul_fire": return Kind.FIRE;
            case "nether_portal": return Kind.NETHER_PORTAL;
            case "end_portal": return Kind.END_PORTAL;
            case "farmland": return Kind.FARMLAND;
            case "wheat": case "carrots": case "potatoes": case "beetroots": return Kind.CROP;
            case "melon_stem": case "pumpkin_stem": case "attached_melon_stem": case "attached_pumpkin_stem": return Kind.STEM;
            case "nether_wart": return Kind.NETHER_WART;
            case "sugar_cane": return Kind.SUGAR_CANE;
            case "cactus": return Kind.CACTUS;
            case "bamboo": return Kind.BAMBOO;
            case "beehive": return Kind.BEEHIVE;
            case "bee_nest": return Kind.BEE_NEST;
            case "hay_block": return Kind.HAY;
            case "chorus_plant": case "chorus_flower": return Kind.CHORUS;
            case "tuff_bricks": case "chiseled_tuff": case "chiseled_tuff_bricks": case "polished_tuff": case "tuff_brick_slab":
            case "tuff_brick_stairs": case "tuff_brick_wall": case "polished_tuff_slab": case "polished_tuff_stairs": return Kind.SIG_TUFF;
            case "trial_spawner": case "vault": return Kind.SIG_TRIAL;
            case "reinforced_deepslate": return Kind.SIG_REINFORCED;
            case "sculk_shrieker": case "sculk_sensor": case "calibrated_sculk_sensor": case "sculk_catalyst": return Kind.SIG_SCULK;
            case "end_portal_frame": return Kind.SIG_PORTAL_FRAME;
            case "infested_stone_bricks": case "infested_mossy_stone_bricks": case "infested_cracked_stone_bricks":
            case "infested_chiseled_stone_bricks": return Kind.SIG_INFESTED_BRICKS;
            case "stone_bricks": case "mossy_stone_bricks": case "cracked_stone_bricks": case "chiseled_stone_bricks":
            case "stone_brick_slab": case "stone_brick_stairs": case "stone_brick_wall": case "mossy_stone_brick_slab":
            case "mossy_stone_brick_stairs": case "mossy_stone_brick_wall": return Kind.SIG_STONE_BRICKS;
            case "iron_bars": return Kind.SIG_IRON_BARS;
            case "rail": return Kind.SIG_RAIL;
            case "cobweb": return Kind.SIG_COBWEB;
            case "oak_fence": case "dark_oak_fence": return Kind.SIG_MINE_FENCE;
            case "mossy_cobblestone": case "mossy_cobblestone_slab": case "mossy_cobblestone_stairs": case "mossy_cobblestone_wall":
                return Kind.SIG_MOSSY_COBBLE;
            case "dirt_path": return Kind.SIG_DIRT_PATH;
            case "dark_oak_planks": return Kind.SIG_DARK_OAK;
            case "crying_obsidian": return Kind.SIG_CRYING_OBSIDIAN;
            case "obsidian": return Kind.SIG_OBSIDIAN;
            case "suspicious_sand": case "suspicious_gravel": return Kind.SIG_SUSPICIOUS;
            case "mud_bricks": case "mud_brick_slab": case "mud_brick_stairs": case "mud_brick_wall": return Kind.SIG_MUD_BRICKS;
            case "chiseled_sandstone": return Kind.SIG_CHISELED_SANDSTONE;
            case "tripwire_hook": return Kind.SIG_TRIPWIRE_HOOK;
            case "potted_red_mushroom": return Kind.SIG_POTTED_MUSHROOM;
            case "budding_amethyst": return Kind.BUDDING_AMETHYST;
            case "small_amethyst_bud": case "medium_amethyst_bud": case "large_amethyst_bud": case "amethyst_cluster": return Kind.AMETHYST_BUD;
            case "kelp": return Kind.KELP_TOP;
            case "spawner": return Kind.SPAWNER;
            default: break;
        }
        if (n.endsWith("_candle")) return Kind.CANDLE;
        if (n.endsWith("_hanging_sign") || n.endsWith("_wall_hanging_sign")) return Kind.SIGN;
        if (n.endsWith("_wall_sign")) return n.equals("oak_wall_sign") || n.equals("spruce_wall_sign") ? Kind.SIGN_WALL : Kind.SIGN;
        if (n.endsWith("_sign")) return Kind.SIGN;
        if (n.endsWith("_wall_banner")) return wallBannerNatural(n) ? Kind.BANNER_WALL : Kind.BANNER;
        if (n.endsWith("_banner")) return Kind.BANNER;
        if (n.endsWith("_bed")) return "head".equals(prop.apply("part")) || prop.apply("part") == null ? Kind.BED : null;
        if (n.endsWith("_concrete_powder")) return Kind.CONCRETE_POWDER;
        if (n.endsWith("_concrete")) return Kind.CONCRETE;
        if (n.endsWith("_stained_glass") || n.endsWith("_stained_glass_pane")) return Kind.STAINED_GLASS;
        if (n.endsWith("_glazed_terracotta")) return glazedNatural(n) ? null : Kind.GLAZED_TERRACOTTA;
        if (n.startsWith("waxed_") && n.contains("copper")) return Kind.SIG_WAXED_COPPER;
        return null;
    }

    private static boolean wallBannerNatural(String n) {
        return n.startsWith("black_") || n.startsWith("brown_") || n.startsWith("gray_") || n.startsWith("light_gray_")
                || n.startsWith("magenta_") || n.startsWith("white_");
    }

    private static boolean glazedNatural(String n) {
        for (String c : new String[]{"black", "cyan", "light_blue", "light_gray", "lime", "orange", "purple", "red", "white", "yellow"})
            if (n.equals(c + "_glazed_terracotta")) return true;
        return false;
    }

    /**
     * Whether a block the scanner sees counts at all. Anti-xray (Paper's engine modes 2 and 3) fills
     * buried stone with fake blocks, chests and ender chests included by default, but only where
     * nothing can see them. A real chest, barrel, shulker box, spawner (any block with a block
     * entity) is always listed in the chunk packet's block entities, and a fake one never is. So a
     * block-entity block counts only if it was listed or the server put it there in front of you
     * since ({@code listed}), however open it looks (fake chests sit next to each other, so one can
     * look open through another). Any other block counts only if it touches air or something
     * see-through that isn't itself a fake ({@code exposed}).
     */
    public static boolean visible(boolean blockEntity, boolean listed, boolean exposed) {
        return blockEntity ? listed : exposed;
    }

    /**
     * What a block of kind {@code k} at height {@code y} counts as once its surroundings are known:
     * plain deepslate only above the deepslate layer (natural deepslate never goes above y 8), a
     * sea lantern touching water as the ocean's own.
     */
    public static Kind refine(Kind k, int y, boolean touchesWater) {
        if (k == Kind.DEEPSLATE_PLAIN) return y > 8 ? Kind.DEEPSLATE_HIGH : null;
        if (k == Kind.SEA_LANTERN && touchesWater) return Kind.SEA_LANTERN_WET;
        return k;
    }

    /** Whether a section whose lowest block is at {@code minY} could hold a trace of kind {@code k} (the scanner's quick palette check). */
    public static boolean worthLooking(Kind k, int sectionMinY) {
        if (k == null) return false;
        if (k == Kind.DEEPSLATE_PLAIN) return sectionMinY + 15 > 8;
        return true;
    }

    // ------------------------------------------------------------------ what one chunk holds

    /** Points kept per chunk and kind in full; past that, one in eight is kept and stands for the rest. */
    public static final int POINTS_PER_KIND = 256, POINTS_PER_CHUNK = 6144;

    /**
     * A trace packed in an int: x and z within its chunk (4 bits each), height (10 bits, y + 512),
     * kind (8 bits) and how far under the surface it is (6 bits: 0 to 63 blocks).
     */
    public static int pack(int lx, int y, int lz, int kind, int depth) {
        return (lx & 15) | ((lz & 15) << 4) | (((y + 512) & 1023) << 8) | ((kind & 255) << 18) | (Math.max(0, Math.min(63, depth)) << 26);
    }

    public static int pLx(int p) { return p & 15; }

    public static int pLz(int p) { return (p >>> 4) & 15; }

    public static int pY(int p) { return ((p >>> 8) & 1023) - 512; }

    public static int pKind(int p) { return (p >>> 18) & 255; }

    public static int pDepth(int p) { return (p >>> 26) & 63; }

    /** Everything found in one chunk: its blocks (from a scan) or the entities seen in it. */
    public static final class Facts {
        public int cx, cz;
        /** Counts by height band and kind; a band's row is only allocated once something is in it. */
        public final int[][] counts = new int[BANDS][];
        /** Where the traces are (see {@link #pack}); bulk kinds are sampled past {@link #POINTS_PER_KIND}. */
        public int[] points = new int[8];
        public int nPoints;
        private int[] seen;
        /** Spawners as "mob@x,y,z#flags" (see {@link #spawnerClass}). */
        public final List<String> spawners = new ArrayList<>();
        /** Floating text (stack counts and the like) as "text@x,y,z". */
        public final List<String> holograms = new ArrayList<>();
        public final List<String> signs = new ArrayList<>(), heads = new ArrayList<>(), frameItems = new ArrayList<>(), players = new ArrayList<>();
        public int beaconsLit;
        // amethyst: budding blocks (and those with a free face), free faces, faces with a bud, bud stages added up, clusters
        public int budding, buddingFree, faces, occupied, stageSum, clusters;
        public long budX, budY, budZ;
        // kelp: tops, tops with water above, those grown (age 24-25), their ages added up
        public int kelpTops, kelpGrowable, kelpGrown, kelpAgeSum;
        // bee nests and those full of honey
        public int nests, nestsFull;
        public long scannedAt;

        public Facts() {}

        public Facts(int cx, int cz) {
            this.cx = cx;
            this.cz = cz;
        }

        public int count(Kind k) { return c(DEEP, k.ordinal()) + c(MID, k.ordinal()) + c(SURFACE, k.ordinal()); }

        /** How many of kind {@code k} (ordinal) in height band {@code band}. */
        public int c(int band, int k) {
            int[] row = counts[band];
            return row == null ? 0 : row[k];
        }

        private int[] row(int band) {
            int[] r = counts[band];
            if (r == null) counts[band] = r = new int[K];
            return r;
        }

        /** One block (or entity) of kind {@code k} at world (x, y, z), {@code depth} blocks under the surface. */
        public void add(Kind k, int x, int y, int z, int depth) {
            row(band(y))[k.ordinal()]++;
            if (!k.evidence()) return;
            if (seen == null) seen = new int[K];
            int s = ++seen[k.ordinal()];
            if (s > POINTS_PER_KIND && (s & 7) != 0) return;
            if (nPoints >= POINTS_PER_CHUNK) return;
            if (nPoints == points.length) points = java.util.Arrays.copyOf(points, nPoints * 2);
            points[nPoints++] = pack(x & 15, y, z & 15, k.ordinal(), depth);
        }

        /** Adds another chunk's counts and notes (not its points) into this one: for judging structures around a spot. */
        public void addAll(Facts o) {
            for (int b = 0; b < BANDS; b++) {
                int[] from = o.counts[b];
                if (from == null) continue;
                int[] to = row(b);
                for (int k = 0; k < K; k++) to[k] += from[k];
            }
            beaconsLit += o.beaconsLit;
            budding += o.budding;
            buddingFree += o.buddingFree;
            faces += o.faces;
            occupied += o.occupied;
            stageSum += o.stageSum;
            clusters += o.clusters;
            budX += o.budX;
            budY += o.budY;
            budZ += o.budZ;
            kelpTops += o.kelpTops;
            kelpGrowable += o.kelpGrowable;
            kelpGrown += o.kelpGrown;
            kelpAgeSum += o.kelpAgeSum;
            nests += o.nests;
            nestsFull += o.nestsFull;
            scannedAt = Math.max(scannedAt, o.scannedAt);
        }

        /**
         * Whether there's anything here worth remembering in dimension {@code d}: a trace that can
         * count there (not sugar cane by a river or kelp in the sea), a structure's signature (needed
         * to judge its neighbours), a spawner, something the entity scan saw, or a sign of time spent nearby.
         */
        public boolean worthKeeping(Dim d) {
            if (!spawners.isEmpty() || !frameItems.isEmpty() || !players.isEmpty() || !holograms.isEmpty()) return true;
            for (int b = 0; b < BANDS; b++) {
                int[] r = counts[b];
                if (r == null) continue;
                for (int k = 0; k < K; k++) {
                    if (r[k] == 0) continue;
                    Kind kind = KINDS[k];
                    if (kind.group == Group.SIGNATURE) return true;
                    if (!kind.evidence()) continue;
                    Spec sp = kind.spec[d.ordinal()];
                    if (sp.anywhere || (sp.bands & (1 << b)) != 0) continue;
                    return true;
                }
            }
            return amethystHours(this) >= 0 || kelpGrown >= 2 || nestsFull >= 1;
        }

        // ---- a line of text for the saved memory (kinds by name, so it survives new kinds being added)

        public String toLine() {
            StringBuilder sb = new StringBuilder();
            sb.append(cx).append(',').append(cz).append('|').append(scannedAt).append('|');
            boolean first = true;
            for (int k = 0; k < K; k++) {
                int a = c(DEEP, k), b = c(MID, k), c = c(SURFACE, k);
                if (a == 0 && b == 0 && c == 0) continue;
                if (!first) sb.append(';');
                first = false;
                sb.append(KINDS[k].name()).append('=').append(a).append('/').append(b).append('/').append(c);
            }
            sb.append('|');
            // points grouped by kind: KIND:p,p,p;KIND:p...
            Map<Integer, StringBuilder> byKind = new java.util.TreeMap<>();
            for (int i = 0; i < nPoints; i++) {
                int p = points[i];
                StringBuilder s = byKind.computeIfAbsent(pKind(p), kk -> new StringBuilder());
                if (s.length() > 0) s.append(',');
                s.append(Integer.toString(p & ~(255 << 18), 36));
            }
            first = true;
            for (Map.Entry<Integer, StringBuilder> e : byKind.entrySet()) {
                if (!first) sb.append(';');
                first = false;
                sb.append(KINDS[e.getKey()].name()).append(':').append(e.getValue());
            }
            sb.append('|').append(joinClean(spawners)).append('|').append(joinClean(signs)).append('|').append(joinClean(heads));
            sb.append('|').append(joinClean(frameItems)).append('|').append(joinClean(holograms)).append('|').append(joinClean(players)).append('|');
            sb.append(beaconsLit).append(',').append(budding).append(',').append(buddingFree).append(',').append(faces).append(',')
                    .append(occupied).append(',').append(stageSum).append(',').append(clusters).append(',').append(budX).append(',')
                    .append(budY).append(',').append(budZ).append(',').append(kelpTops).append(',').append(kelpGrowable).append(',')
                    .append(kelpGrown).append(',').append(kelpAgeSum).append(',').append(nests).append(',').append(nestsFull);
            return sb.toString();
        }

        public static Facts fromLine(String line) {
            try {
                String[] p = line.split("\\|", -1);
                if (p.length < 11) return null;
                Facts f = new Facts();
                String[] c = p[0].split(",");
                f.cx = Integer.parseInt(c[0]);
                f.cz = Integer.parseInt(c[1]);
                f.scannedAt = Long.parseLong(p[1]);
                if (!p[2].isEmpty()) {
                    for (String e : p[2].split(";")) {
                        int eq = e.indexOf('=');
                        Kind k = kindNamed(e.substring(0, eq));
                        if (k == null) continue; // a kind from another version
                        String[] n = e.substring(eq + 1).split("/");
                        for (int b = 0; b < BANDS && b < n.length; b++) {
                            int v = Integer.parseInt(n[b]);
                            if (v != 0) f.row(b)[k.ordinal()] = v;
                        }
                    }
                }
                if (!p[3].isEmpty()) {
                    for (String e : p[3].split(";")) {
                        int col = e.indexOf(':');
                        Kind k = kindNamed(e.substring(0, col));
                        if (k == null) continue;
                        for (String v : e.substring(col + 1).split(",")) {
                            int packed = (int) Long.parseLong(v, 36);
                            if (f.nPoints == f.points.length) f.points = java.util.Arrays.copyOf(f.points, f.nPoints * 2);
                            f.points[f.nPoints++] = packed | (k.ordinal() << 18);
                        }
                    }
                }
                split(p[4], f.spawners);
                split(p[5], f.signs);
                split(p[6], f.heads);
                split(p[7], f.frameItems);
                split(p[8], f.holograms);
                split(p[9], f.players);
                String[] n = p[10].split(",");
                int i = 0;
                f.beaconsLit = Integer.parseInt(n[i++]);
                f.budding = Integer.parseInt(n[i++]);
                f.buddingFree = Integer.parseInt(n[i++]);
                f.faces = Integer.parseInt(n[i++]);
                f.occupied = Integer.parseInt(n[i++]);
                f.stageSum = Integer.parseInt(n[i++]);
                f.clusters = Integer.parseInt(n[i++]);
                f.budX = Long.parseLong(n[i++]);
                f.budY = Long.parseLong(n[i++]);
                f.budZ = Long.parseLong(n[i++]);
                f.kelpTops = Integer.parseInt(n[i++]);
                f.kelpGrowable = Integer.parseInt(n[i++]);
                f.kelpGrown = Integer.parseInt(n[i++]);
                f.kelpAgeSum = Integer.parseInt(n[i++]);
                f.nests = Integer.parseInt(n[i++]);
                f.nestsFull = Integer.parseInt(n[i]);
                return f;
            } catch (RuntimeException e) {
                return null;
            }
        }

        private static Kind kindNamed(String s) {
            try {
                return Kind.valueOf(s);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        private static String joinClean(List<String> l) {
            StringBuilder sb = new StringBuilder();
            for (String s : l) {
                if (sb.length() > 0) sb.append('\u001f');
                sb.append(s.replace('|', '/').replace('\u001f', ' ').replace('\n', ' '));
            }
            return sb.toString();
        }

        private static void split(String s, List<String> into) {
            if (s.isEmpty()) return;
            for (String x : s.split("\u001f")) if (!x.isEmpty()) into.add(x);
        }
    }

    /** Text safe for the memory file and labels: no separators, no line breaks, at most 60 characters. */
    public static String clean(String s) {
        if (s == null) return "";
        String t = s.replace('|', '/').replace('\u001f', ' ').replace('\n', ' ').replace('\r', ' ').replace(';', ',').trim();
        return t.length() > 60 ? t.substring(0, 60) : t;
    }

    // ------------------------------------------------------------------ structures around a spot

    /** The structures whose signatures show in {@code f} (a chunk and its neighbours, or a whole spot). */
    public static EnumSet<Ctx> contexts(Facts f, Dim d, int blockX, int blockZ) {
        EnumSet<Ctx> c = EnumSet.noneOf(Ctx.class);
        java.util.function.ToIntFunction<Kind> all = f::count;
        java.util.function.ToIntFunction<Kind> below = k -> f.c(DEEP, k.ordinal()) + f.c(MID, k.ordinal());
        java.util.function.ToIntFunction<Kind> top = k -> f.c(SURFACE, k.ordinal());
        if (d == Dim.OVERWORLD) {
            if (all.applyAsInt(Kind.SIG_TUFF) >= 8 || all.applyAsInt(Kind.SIG_WAXED_COPPER) >= 4 || all.applyAsInt(Kind.SIG_TRIAL) >= 1) c.add(Ctx.TR);
            if (all.applyAsInt(Kind.SIG_REINFORCED) >= 1 || (all.applyAsInt(Kind.DEEPSLATE_FANCY) >= 24
                    && (all.applyAsInt(Kind.SIG_SCULK) >= 3 || all.applyAsInt(Kind.SOUL_LANTERN) >= 1 || all.applyAsInt(Kind.CANDLE_PLAIN) >= 2))) c.add(Ctx.AC);
            if (all.applyAsInt(Kind.SIG_PORTAL_FRAME) >= 1 || all.applyAsInt(Kind.SIG_INFESTED_BRICKS) >= 1
                    || (below.applyAsInt(Kind.SIG_STONE_BRICKS) >= 40 && below.applyAsInt(Kind.SIG_IRON_BARS) >= 1)) c.add(Ctx.SH);
            if (below.applyAsInt(Kind.SIG_RAIL) >= 3 || below.applyAsInt(Kind.SIG_COBWEB) >= 4 || below.applyAsInt(Kind.SIG_MINE_FENCE) >= 6) c.add(Ctx.MS);
            if (below.applyAsInt(Kind.SIG_MOSSY_COBBLE) >= 2) c.add(Ctx.DG);
            if (all.applyAsInt(Kind.BELL) >= 1 || top.applyAsInt(Kind.SIG_DIRT_PATH) >= 6 || top.applyAsInt(Kind.WORKSTATION) >= 2
                    || top.applyAsInt(Kind.HAY) >= 4) c.add(Ctx.VI);
            if (all.applyAsInt(Kind.BREWING_STAND) >= 1 && all.applyAsInt(Kind.SIG_STONE_BRICKS) >= 10) c.add(Ctx.IG); // its basement
            if (top.applyAsInt(Kind.SIG_DARK_OAK) >= 60) c.add(Ctx.MA);
            if (top.applyAsInt(Kind.BANNER_WALL) >= 1) c.add(Ctx.OP);
            if (all.applyAsInt(Kind.SIG_CRYING_OBSIDIAN) >= 1 || (all.applyAsInt(Kind.SIG_OBSIDIAN) >= 2 && all.applyAsInt(Kind.NETHERRACK) >= 2)) c.add(Ctx.RP);
            if (all.applyAsInt(Kind.SIG_SUSPICIOUS) >= 1 || all.applyAsInt(Kind.SIG_MUD_BRICKS) >= 8) c.add(Ctx.TU);
            if (all.applyAsInt(Kind.SIG_CHISELED_SANDSTONE) >= 2 && all.applyAsInt(Kind.TNT) >= 4) c.add(Ctx.DT);
            if (all.applyAsInt(Kind.SIG_TRIPWIRE_HOOK) >= 1 && all.applyAsInt(Kind.SIG_MOSSY_COBBLE) >= 8) c.add(Ctx.JT);
            if (all.applyAsInt(Kind.SIG_POTTED_MUSHROOM) >= 1) c.add(Ctx.SW);
            if (all.applyAsInt(Kind.PRISMARINE) >= 20) c.add(Ctx.OM);
            if (all.applyAsInt(Kind.SEA_LANTERN_WET) >= 1) c.add(Ctx.OR);
        } else if (d == Dim.NETHER) {
            if (all.applyAsInt(Kind.NETHER_BRICKS) >= 20) c.add(Ctx.FO);
            if (all.applyAsInt(Kind.SIG_BLACKSTONE_FANCY) >= 8) c.add(Ctx.BA);
            if (all.applyAsInt(Kind.SIG_CRYING_OBSIDIAN) >= 1 || (all.applyAsInt(Kind.SIG_OBSIDIAN) >= 2 && all.applyAsInt(Kind.GOLD_BLOCK) >= 1)) c.add(Ctx.RP);
        } else {
            if (all.applyAsInt(Kind.PURPUR) >= 20) c.add(Ctx.EC);
            if (Math.abs(blockX) <= 48 && Math.abs(blockZ) <= 48) c.add(Ctx.EX);
        }
        return c;
    }

    // ------------------------------------------------------------------ judging a spot

    public enum Type {
        STASH("Stash"), REGEAR("Regear"), SPAWNERS("Spawner base"), BASE("Base"), TRADING_HALL("Trading hall"),
        VALUABLES("Valuables"), FARM("Farm"), PORTAL("Portal"), CAMP("Small hideout"), NATURAL_SPAWNER("Natural spawner"),
        ACTIVITY("Long-loaded area"), TRACES("Player traces");

        public final String label;

        Type(String label) { this.label = label; }
    }

    /** One judged spot. */
    public static final class Verdict {
        public Type type = Type.TRACES;
        /** How sure it is that this is a real base or stash (0..1, never shown above 99%), and the score behind it. */
        public double confidence, z;
        /** How likely it's still untouched (0..1). */
        public double ungriefed;
        /** It looks raided: its storage gone, blast leftovers, rubble, fire, a gloating sign... (see {@link #raidScore}). */
        public boolean raided;
        /** How much points to a raid (0 none; 2+ clearly raided). */
        public double raid;
        /** Something there nature never makes. Nothing is ever reported without it. */
        public boolean anchored;
        /** It sits at the surface (Overworld: within 4 blocks of the open sky), rather than underground. */
        public boolean surface;
        /** Enough there to be a base rather than a stop on the way somewhere (a chest, a bed, a crafting table). */
        public boolean substance;
        /** How much of each kind counts there (structures' own blocks taken out). */
        public final double[] amount = new double[K];
        public EnumSet<Ctx> contexts = EnumSet.noneOf(Ctx.class);
        public double storage, valuables, spawnerValue, lights, build, farm, decor, villagers, pets, portals;
        public int furnitureTypes, lit, placedSpawners, unsureSpawners;
        public final Map<String, Integer> spawnerMobs = new java.util.TreeMap<>();
        /** Typical depth under the surface, and height, of what's there. */
        public int depth, y;
        public double amethystHours = -1, kelpHours = -1;
        public boolean beesBusy;
        public final List<String> rare = new ArrayList<>(), reasons = new ArrayList<>(), griefSigns = new ArrayList<>();

        public int n(Kind k) { return (int) Math.round(amount[k.ordinal()]); }

        double a(Kind k) { return amount[k.ordinal()]; }
    }

    public static final int SPAWNER_NATURAL = 0, SPAWNER_UNSURE = 1, SPAWNER_PLACED = 2;

    /**
     * Whether a spawner of {@code mob} could be one nature made, judged from what's right around it
     * ({@code flags}, from the scanner: f = cobblestone or mossy cobblestone floor under it, m =
     * mossy cobblestone within 4 blocks, w = a cobweb within 3, b = stone bricks within 3, n =
     * nether bricks within 3, k = polished blackstone bricks within 3).
     * <ul>
     *   <li>Natural: a dungeon's zombie, skeleton or spider on its cobblestone floor with mossy
     *   cobblestone around; a mineshaft's cave spider in cobwebs; a stronghold's silverfish among
     *   stone bricks; a woodland mansion's spider; a fortress's blaze; a bastion's magma cube.</li>
     *   <li>Placed: any other mob. Nature never makes a spawner of it.</li>
     *   <li>Unsure: a dungeon mob with nothing of its structure around it (no mossy cobblestone,
     *   cobwebs, rails, stone bricks... in the chunks around): placed there, or a dungeon players dug
     *   out (a player spot either way), or one whose data didn't come through.</li>
     * </ul>
     */
    public static int spawnerClass(String mob, String flags, Dim d, EnumSet<Ctx> ctx) {
        String m = mob.startsWith("minecraft:") ? mob.substring(10) : mob;
        if (m.isEmpty()) return SPAWNER_UNSURE;
        boolean floor = flags.indexOf('f') >= 0, mossy = flags.indexOf('m') >= 0, web = flags.indexOf('w') >= 0;
        boolean bricks = flags.indexOf('b') >= 0, netherBricks = flags.indexOf('n') >= 0, blackstone = flags.indexOf('k') >= 0;
        if (d == Dim.OVERWORLD) {
            boolean dungeon = (floor && mossy) || ctx.contains(Ctx.DG);
            switch (m) {
                case "zombie", "skeleton" -> { return dungeon ? SPAWNER_NATURAL : SPAWNER_UNSURE; }
                case "spider" -> { return dungeon || ctx.contains(Ctx.MA) ? SPAWNER_NATURAL : SPAWNER_UNSURE; }
                case "cave_spider" -> { return web || ctx.contains(Ctx.MS) ? SPAWNER_NATURAL : SPAWNER_UNSURE; }
                case "silverfish" -> { return bricks || ctx.contains(Ctx.SH) ? SPAWNER_NATURAL : SPAWNER_UNSURE; }
                default -> { return SPAWNER_PLACED; }
            }
        }
        if (d == Dim.NETHER) {
            if (m.equals("blaze")) return netherBricks || ctx.contains(Ctx.FO) ? SPAWNER_NATURAL : SPAWNER_UNSURE;
            if (m.equals("magma_cube")) return blackstone || ctx.contains(Ctx.BA) ? SPAWNER_NATURAL : SPAWNER_UNSURE;
            return SPAWNER_PLACED;
        }
        return SPAWNER_PLACED; // the End has no spawners of its own
    }

    /**
     * Kinds that are only decisive below the surface, but decisive anywhere past this many (after
     * what structures around them hold): more chests or furnaces than any village has.
     */
    private static final EnumMap<Kind, Integer> DEC_ANY = new EnumMap<>(Map.of(Kind.CHEST, 16, Kind.CHEST_DOUBLE, 4, Kind.BARREL, 12, Kind.FURNACE, 12));

    private static final String[] GRIEF_WORDS = {"grief", "raided", "raid by", "rip ", "rip.", "gg", " ez", "ez ", "was here", "bozo", "cope",
            "nuked", "looted", "destroyed", "get rekt", "rekt", "l + ratio", "too easy"};

    /** Furniture by what it's for: each sort present once counts once. */
    private static final Kind[][] FURNITURE = {
            {Kind.CRAFTING_TABLE}, {Kind.FURNACE, Kind.FURNACE_LIT}, {Kind.ANVIL, Kind.ANVIL_DAMAGED}, {Kind.ENCHANTING_TABLE},
            {Kind.BREWING_STAND}, {Kind.BED}, {Kind.WORKSTATION, Kind.LECTERN}, {Kind.RESPAWN_ANCHOR, Kind.LODESTONE},
            {Kind.JUKEBOX, Kind.NOTE_BLOCK}, {Kind.CHISELED_BOOKSHELF}, {Kind.CRAFTER}, {Kind.CAULDRON}};

    /** Kinds there are usually lots of (walls, floors, fields): they count for "built", not as items. */
    static boolean bulk(Kind k) {
        return k.group == Group.BUILD || k == Kind.FARMLAND || k == Kind.CROP || k == Kind.SUGAR_CANE || k == Kind.CACTUS
                || k == Kind.BAMBOO || k == Kind.HAY || k == Kind.STEM || k == Kind.NETHER_WART || k == Kind.CHORUS;
    }

    /** How telling one block of a kind is (which blocks a spot is named and drawn by). */
    static int importance(Kind k) {
        return switch (k) {
            case SPAWNER_PLACED, SHULKER, NETHERITE_BLOCK, DRAGON_EGG -> 10;
            case BEACON, DIAMOND_BLOCK, SPAWNER_UNSURE -> 9;
            case CHEST_DOUBLE, ENDER_CHEST, EMERALD_BLOCK, CONDUIT, HEAVY_CORE -> 8;
            case CHEST, BARREL, TRAPPED_CHEST, HIDDEN_STORAGE, ANCIENT_DEBRIS -> 7;
            case FURNACE_LIT, ENCHANTING_TABLE, ANVIL, BREWING_STAND, RESPAWN_ANCHOR, IRON_BLOCK, GOLD_BLOCK, VILLAGER -> 6;
            case HOPPER, FRAME_FILLED, ARMOR_STAND, BED, CRAFTING_TABLE, FURNACE -> 5;
            default -> bulk(k) ? 1 : 3;
        };
    }

    /**
     * Works out what a spot is from what counts there. The confidence is a score turned into a
     * chance, built so that it reads true on a busy server:
     * <ul>
     *   <li>Storage and valuables count most, on a log scale (the 30th chest matters less than the
     *   3rd). Shulker boxes count as both; a placed spawner is the most valuable single block.</li>
     *   <li>Furniture counts by sort (a crafting table, furnace, anvil, enchanting table...), not
     *   by number; lit furnaces mean someone's using it; lights, placed building blocks, farms and
     *   redstone, decorations, villagers and pets add a little each.</li>
     *   <li>Depth: well underground (20+ blocks under the surface) adds the most; at the surface it
     *   takes a lot away. Everyone leaves things around at the surface; bases are hidden below.</li>
     *   <li>A stop on the way (no more than a chest or an ender chest, a few pieces of furniture, a
     *   few torches) takes a lot away: that's a player passing through, not a base.</li>
     *   <li>Without anything nature never makes there, it stays below 50% whatever the score.</li>
     * </ul>
     */
    /** Overworld heights at or below this count as bedrock level (bedrock starts at y -64, up to -60). */
    public static final int BEDROCK_LEVEL = -48;

    static void score(Verdict v, Dim d) {
        double shulkers = v.a(Kind.SHULKER);
        v.storage = 4 * shulkers + 2 * v.a(Kind.CHEST_DOUBLE) + v.a(Kind.CHEST) + v.a(Kind.BARREL) + 1.2 * v.a(Kind.TRAPPED_CHEST)
                + v.a(Kind.HIDDEN_STORAGE) + 0.5 * v.a(Kind.ENDER_CHEST);
        v.spawnerValue = 12 * v.placedSpawners + 6 * v.unsureSpawners;
        double other = 6 * v.a(Kind.NETHERITE_BLOCK) + 6 * v.a(Kind.BEACON) + 4 * v.a(Kind.DIAMOND_BLOCK) + 3 * v.a(Kind.EMERALD_BLOCK)
                + v.a(Kind.IRON_BLOCK) + v.a(Kind.GOLD_BLOCK) + 3 * v.a(Kind.CONDUIT) + 8 * v.a(Kind.DRAGON_EGG) + 2 * v.a(Kind.HEAVY_CORE)
                + 2 * v.a(Kind.ANCIENT_DEBRIS) + 0.5 * v.a(Kind.RAW_GOLD_BLOCK) + 0.3 * v.a(Kind.LAPIS_BLOCK);
        v.valuables = v.spawnerValue + other + 3 * shulkers;
        v.furnitureTypes = 0;
        for (Kind[] g : FURNITURE) {
            double n = 0;
            for (Kind k : g) n += v.a(k);
            if (n >= 0.5) v.furnitureTypes++;
        }
        if (v.a(Kind.BOOKSHELF) >= 6 && v.a(Kind.CHISELED_BOOKSHELF) < 0.5) v.furnitureTypes++;
        v.lit = v.n(Kind.FURNACE_LIT);
        v.lights = 0;
        v.build = 0;
        v.farm = 0;
        for (Kind k : KINDS) {
            double a = v.a(k);
            if (a <= 0) continue;
            if (k.group == Group.LIGHT) v.lights += a;
            else if (k.group == Group.BUILD) {
                double f = switch (k) {
                    case COBBLED_DEEPSLATE -> 0.2;
                    case GLASS, DEEPSLATE_HIGH, END_STONE, BLACKSTONE, PRISMARINE, SOUL_SAND -> 0.5;
                    default -> 1;
                };
                v.build += a * f;
            } else if (k.group == Group.FARM || (k.group == Group.REDSTONE && k != Kind.CRAFTER)) v.farm += a;
        }
        v.decor = 1.5 * v.a(Kind.FRAME_FILLED) + v.a(Kind.FRAME_EMPTY) + v.a(Kind.ARMOR_STAND) + v.a(Kind.PAINTING)
                + 0.5 * (v.a(Kind.SIGN) + v.a(Kind.SIGN_WALL) + v.a(Kind.BANNER) + v.a(Kind.BANNER_WALL))
                + v.a(Kind.HEAD_PLAYER) + v.a(Kind.HEAD_MOB) + v.a(Kind.HEAD_SKELETON) + v.a(Kind.HEAD_DRAGON) + v.a(Kind.END_CRYSTAL);
        v.villagers = v.a(Kind.VILLAGER);
        v.pets = v.a(Kind.TAMED) + v.a(Kind.NAMED) + v.a(Kind.LEASH);
        v.portals = v.a(Kind.NETHER_PORTAL) + v.a(Kind.END_PORTAL);

        double z = -4.5;
        z += 1.8 * Math.log1p(v.storage);
        z += 2.0 * Math.log1p(v.valuables);
        z += 0.7 * Math.min(v.furnitureTypes, 6);
        z += 0.5 * Math.min(v.lit, 3);
        z += 0.25 * Math.log1p(v.lights);
        z += 0.6 * Math.log1p(v.build / 8);
        z += 0.6 * Math.log1p(v.farm / 4);
        z += 0.6 * Math.log1p(v.decor);
        z += 1.2 * Math.log1p(v.villagers);
        z += 0.5 * Math.min(v.pets, 3);
        if (v.portals >= 4) z += 0.5;
        // depth
        v.surface = false;
        if (d == Dim.OVERWORLD) {
            if (v.depth >= 20) z += 2.0;
            else if (v.depth >= 8) z += 1.4;
            // right down by the bedrock: where people who don't want to be found build
            if (v.y <= BEDROCK_LEVEL) z += 0.9;
            else if (v.depth < 4) {
                // everyone leaves things lying around up here; valuables are another matter
                z -= 2.0 - Math.min(1.5, 0.15 * v.valuables);
                v.surface = true;
            }
        } else if (d == Dim.NETHER) {
            z += v.y >= 128 ? 1.0 : 0.5;
        }
        // a stop on the way: a chest at most, some furniture, a few torches
        boolean stop = v.storage <= 1.5 && v.valuables == 0 && v.furnitureTypes <= 3 && v.decor <= 1 && v.farm < 8 && v.build < 40
                && v.lights < 12 && v.villagers < 3;
        if (stop) z -= 2.5;
        v.z = z;
        double p = 1 / (1 + Math.exp(-z));
        if (!v.anchored) p = Math.min(p, 0.5);
        v.confidence = p;
        v.substance = v.storage >= 6 || v.valuables >= 6 || (v.furnitureTypes >= 4 && v.storage >= 3) || v.villagers >= 5 || v.build >= 150
                || v.farm >= 30 || v.decor >= 4;
    }

    private static Type type(Verdict v, int span) {
        double shulkers = v.a(Kind.SHULKER);
        double cStorage = 1.8 * Math.log1p(v.storage), cFarm = 0.6 * Math.log1p(v.farm / 4), cFurn = 0.7 * v.furnitureTypes;
        double cBuild = 0.6 * Math.log1p(v.build / 8);
        double otherValuables = v.valuables - v.spawnerValue - 3 * shulkers;
        if (v.villagers >= 5) return Type.TRADING_HALL;
        if (v.placedSpawners + v.unsureSpawners >= 1 && v.spawnerValue >= Math.max(v.storage, otherValuables)) return Type.SPAWNERS;
        if ((v.storage >= 10 || shulkers >= 3) && v.furnitureTypes <= 3 && cStorage >= Math.max(cFarm, cBuild)) return Type.STASH;
        // a regear is shulker boxes of gear (with an ender chest, often): chests by an ender chest are someone's camp
        if (shulkers >= 1 && v.storage < 10 && span <= 16 && v.furnitureTypes <= 3) return Type.REGEAR;
        if (otherValuables >= 6 && otherValuables >= v.storage) return Type.VALUABLES;
        if (v.farm >= 20 && cFarm >= Math.max(cStorage, cFurn)) return Type.FARM;
        if (v.portals >= 4 && v.storage < 2 && v.valuables == 0 && v.furnitureTypes <= 1) return Type.PORTAL;
        return v.substance ? Type.BASE : Type.CAMP;
    }

    /** Blocks that survive TNT and end crystals (blast resistance 600+): what's left standing after a raid. */
    private static final Kind[] BLAST_PROOF = {Kind.ENDER_CHEST, Kind.ENCHANTING_TABLE, Kind.ANVIL, Kind.RESPAWN_ANCHOR, Kind.NETHERITE_BLOCK};
    /** Player blocks an explosion takes out (torches don't count: raiders light the place up themselves). */
    private static final Group[] BLAST_WEAK = {Group.STORAGE, Group.BUILD, Group.DECOR, Group.UTILITY};

    /**
     * How much points to a raid, from what's left. Raiders blow bases up and take what they can
     * carry, so a raided base is:
     * <ul>
     *   <li>blast leftovers: ender chests, enchanting tables, anvils, respawn anchors standing on their
     *   own (they survive TNT and crystals) with little of the weak blocks a base is built from;</li>
     *   <li>rubble: player blocks scattered one by one, the walls and floors between them blown out
     *   (most blocks with no other player block touching them);</li>
     *   <li>furniture with the storage gone;</li>
     *   <li>unexploded TNT, fresh loot on the floor deep down, fire, a gloating sign (in {@link #ungriefed}).</li>
     * </ul>
     * Shulker boxes, valuables and a lot of storage count against it: raiders take those first.
     */
    static double raidScore(Verdict v, List<Pt> pts) {
        double r = 0;
        double proof = 0, weak = 0;
        for (Kind k : BLAST_PROOF) proof += v.a(k);
        java.util.Set<Long> at = new java.util.HashSet<>();
        int counted = 0;
        for (Pt p : pts) {
            Group g = p.kind().group;
            boolean player = g == Group.STORAGE || g == Group.BUILD || g == Group.UTILITY || g == Group.DECOR || g == Group.LIGHT;
            if (!player) continue;
            at.add(cell(p.x(), p.y(), p.z()));
            counted++;
        }
        for (Kind k : KINDS) {
            if (java.util.Arrays.asList(BLAST_PROOF).contains(k)) continue;
            for (Group g : BLAST_WEAK) {
                if (k.group == g) {
                    weak += v.a(k);
                    break;
                }
            }
        }
        if (proof >= 3 && proof >= 1.5 * weak) {
            r += 2.0;
            v.griefSigns.add("only blast-proof blocks left");
        }
        // rubble: how many player blocks have no other player block touching them (26 around)
        if (counted >= 12) {
            int alone = 0;
            for (Pt p : pts) {
                Group g = p.kind().group;
                if (!(g == Group.STORAGE || g == Group.BUILD || g == Group.UTILITY || g == Group.DECOR || g == Group.LIGHT)) continue;
                boolean touching = false;
                for (int dx = -1; dx <= 1 && !touching; dx++)
                    for (int dy = -1; dy <= 1 && !touching; dy++)
                        for (int dz = -1; dz <= 1 && !touching; dz++)
                            if ((dx | dy | dz) != 0 && at.contains(cell(p.x() + dx, p.y() + dy, p.z() + dz))) touching = true;
                if (!touching) alone++;
            }
            double frac = alone / (double) counted;
            if (frac >= 0.5 && v.build >= 8) {
                r += 1.7;
                v.griefSigns.add("scattered rubble");
            }
        }
        if (v.a(Kind.TNT) >= 1 && v.farm < 20) {
            r += 0.6;
            v.griefSigns.add("TNT left lying");
        }
        if (v.a(Kind.ITEM_DEEP) >= 3) {
            r += 0.8;
            v.griefSigns.add("loot on the floor");
        }
        // raiders take these first: if they're still here, it isn't raided
        r -= 1.0 * Math.min(2, v.a(Kind.SHULKER));
        if (v.storage >= 16) r -= 1.0;
        if (!v.rare.isEmpty() || v.placedSpawners > 0) r -= 0.8;
        return Math.max(0, r);
    }

    /**
     * How likely the spot is still untouched. Chests can't be looked into from outside, so this
     * goes by what's left: shulker boxes, valuables, filled item frames and plenty of storage are
     * what a raider takes first; a base with beds and furnaces but no storage left, empty item
     * frames, fire (it only lasts on netherrack in the Overworld) or a gloating sign point the
     * other way.
     */
    static double ungriefed(Verdict v, List<String> signs) {
        double u = 0.4 - v.raid;
        double shulkers = v.a(Kind.SHULKER);
        if (shulkers >= 1) u += Math.min(2.0, 1.2 + 0.2 * (shulkers - 1));
        double chests = v.a(Kind.CHEST) + 2 * v.a(Kind.CHEST_DOUBLE) + v.a(Kind.BARREL) + v.a(Kind.TRAPPED_CHEST);
        if (chests >= 6) u += 0.6;
        if (v.a(Kind.CHEST_DOUBLE) >= 4) u += 0.3;
        if (!v.rare.isEmpty()) u += 1.0;
        if (v.placedSpawners + v.unsureSpawners > 0) u += 0.6; // a raider breaks spawners to take them
        if (v.a(Kind.FRAME_FILLED) >= 1) u += 0.6;
        if (v.a(Kind.ENCHANTING_TABLE) >= 1 && v.a(Kind.BOOKSHELF) >= 10) u += 0.3;
        if (v.lit > 0) u += 0.3;
        if (v.a(Kind.FRAME_EMPTY) >= 2 && v.a(Kind.FRAME_FILLED) < 1) {
            u -= 0.8;
            v.griefSigns.add("empty item frames");
        }
        double furniture = v.a(Kind.BED) + v.a(Kind.CRAFTING_TABLE) + v.a(Kind.FURNACE) + v.a(Kind.FURNACE_LIT) + v.a(Kind.ANVIL)
                + v.a(Kind.ENCHANTING_TABLE) + v.a(Kind.BREWING_STAND);
        boolean lived = v.type == Type.BASE || v.type == Type.CAMP;
        if (lived && furniture >= 4 && v.storage < 1) {
            u -= 1.2;
            v.griefSigns.add("no storage left");
        }
        if (v.a(Kind.FIRE) > 0) {
            u -= 1.5;
            v.griefSigns.add("fire");
        }
        for (String s : signs) {
            String l = " " + s.toLowerCase(Locale.ROOT) + " ";
            for (String w : GRIEF_WORDS) {
                if (l.contains(w)) {
                    u -= 2.0;
                    v.griefSigns.add("sign: \"" + s + "\"");
                    break;
                }
            }
        }
        double p = 1 / (1 + Math.exp(-u));
        return Math.max(0.03, Math.min(0.97, p));
    }

    /** Why it was flagged, most telling first ("6 shulker boxes", "deep underground (y -54)", "in use: lit furnace"...). */
    private static void reasons(Verdict v, Dim d) {
        List<String> r = v.reasons;
        if (v.placedSpawners > 0) r.add(v.placedSpawners + (v.placedSpawners == 1 ? " placed spawner" : " placed spawners"));
        if (v.unsureSpawners > 0) r.add(v.unsureSpawners + (v.unsureSpawners == 1 ? " spawner outside any dungeon" : " spawners outside any dungeon"));
        String s = summary(v, 4);
        if (!s.isEmpty()) r.add(s);
        if (d == Dim.OVERWORLD) {
            if (v.y <= BEDROCK_LEVEL) r.add("at bedrock level (y " + v.y + ")");
            else if (v.depth >= 8) r.add((v.depth >= 63 ? "63+" : Integer.toString(v.depth)) + " blocks underground (y " + v.y + ")");
            else if (v.surface) r.add("at the surface (y " + v.y + ")");
        } else if (d == Dim.NETHER && v.y >= 128) r.add("on the Nether roof");
        if (v.lit > 0) r.add("in use: " + (v.lit == 1 ? "a lit furnace" : v.lit + " lit furnaces"));
        if (v.a(Kind.ENCHANTING_TABLE) >= 1 && v.a(Kind.BOOKSHELF) >= 10) r.add("enchanting setup");
        if (v.build >= 40) r.add("built: " + Math.round(v.build) + " placed blocks");
    }

    // ------------------------------------------------------------------ time clues

    /** Minutes, on average, between random-tick growths of one budding amethyst face (1/5 chance, 1 of 6 faces, 3 ticks per 4096 blocks). */
    public static final double MIN_PER_BUD_STEP = 4096.0 / 3.0 * 5 * 6 / 20.0 / 60.0;
    /** Minutes between growths of one kelp top (14% a random tick). */
    public static final double MIN_PER_KELP_STEP = 4096.0 / 3.0 / 0.14 / 20.0 / 60.0;

    /** Past this many growth steps per face a geode is all clusters: estimates stop there ("4+ h"). */
    static final double AMETHYST_LAMBDA_CAP = 7.0;
    public static final double AMETHYST_CAP_HOURS = AMETHYST_LAMBDA_CAP * 4096.0 / 3.0 * 5 * 6 / 20.0 / 3600.0;

    /** Expected stage (0 to 4, a cluster) of one face after {@code lambda} growth chances on average. */
    static double meanStage(double lambda) {
        double p = Math.exp(-lambda), sum = 0, cum = 0;
        for (int k = 0; k < 4; k++) {
            sum += k * p;
            cum += p;
            p *= lambda / (k + 1);
        }
        return sum + 4 * (1 - cum);
    }

    /**
     * Hours someone spent within 128 blocks of a geode, from how grown it is; -1 when the geode
     * doesn't show it. Freshly generated, 35% of budding blocks get one bud of a random size; then
     * every face of every budding block grows a step about every 34 minutes while a player is near
     * (random ticks), small, medium, large, cluster. So the share of free faces covered and how far
     * they've grown give the time.
     */
    public static double amethystHours(Facts f) {
        if (f.faces < 10 || f.buddingFree < 5) return -1;
        double oNat = Math.min(0.9, 0.35 * f.buddingFree / (double) f.faces);
        double o = f.occupied / (double) f.faces;
        double sigma = Math.sqrt(oNat * (1 - oNat) / f.faces);
        if (o < Math.max(0.5, oNat + 4 * sigma)) return -1;
        double mNat = oNat * 2.5;
        double m = f.stageSum / (double) f.faces;
        double mAdj = Math.max(0, (m - mNat) / (1 - oNat));
        double lo = 0, hi = AMETHYST_LAMBDA_CAP;
        if (mAdj >= meanStage(hi)) return AMETHYST_CAP_HOURS; // nearly all clusters: at least this long
        for (int i = 0; i < 60; i++) {
            double mid = (lo + hi) / 2;
            if (meanStage(mid) < mAdj) lo = mid;
            else hi = mid;
        }
        return lo * MIN_PER_BUD_STEP / 60.0;
    }

    /**
     * Hours near some kelp, from how grown it is; -1 when it doesn't show. Kelp generates with its
     * top at age 20 to 23 and grows a block (and an age) about every 8 minutes near a player until
     * age 25, so tops at 24-25 only come from time spent near them. Only tops with water above can
     * grow, so only they count. A lower bound once they've all topped out.
     */
    public static double kelpHours(Facts f) {
        if (f.kelpGrowable < 8) return -1;
        if (f.kelpGrown * 10 < f.kelpGrowable * 4) return -1;
        double mean = f.kelpAgeSum / (double) f.kelpGrowable;
        double steps = Math.max(0, mean - 21.5);
        return steps * MIN_PER_KELP_STEP / 60.0;
    }

    // ------------------------------------------------------------------ grouping traces into spots

    public static long key(int cx, int cz) { return ((long) cx << 32) | (cz & 0xFFFFFFFFL); }

    public static int keyX(long k) { return (int) (k >> 32); }

    public static int keyZ(long k) { return (int) k; }

    /** A chunk and the chunks within {@code r} of it, added up (counts only: for structures). */
    public static Facts neighbourhood(Map<Long, Facts> facts, long key, int r) {
        Facts out = new Facts(keyX(key), keyZ(key));
        int x = keyX(key), z = keyZ(key);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                Facts n = facts.get(key(x + dx, z + dz));
                if (n != null) out.addAll(n);
            }
        }
        return out;
    }

    /** One trace, ready to be grouped: where, what, how deep, how many blocks it stands for. */
    private record Pt(int x, int y, int z, Kind kind, int depth, double w, long chunk, boolean explained) {}

    /** Traces closer than this (x/z, y) belong together; spots closer than {@link #MERGE_H}/{@link #MERGE_V} are one place. */
    static final int LINK_H = 6, LINK_V = 5, MERGE_H = 12, MERGE_V = 8;

    /** A judged spot. */
    public static final class Spot {
        public final List<Long> chunks = new ArrayList<>();
        public int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        public int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        /** The middle of what's there, and its most telling block (what the spot is remembered by). */
        public int centerX, centerY, centerZ, anchorX, anchorY, anchorZ;
        /** The blocks that gave it away, most telling first: x, y, z, kind ordinal. */
        public final List<int[]> spots = new ArrayList<>();
        public final List<String> signs = new ArrayList<>(), heads = new ArrayList<>(), frameItems = new ArrayList<>(), holograms = new ArrayList<>(),
                players = new ArrayList<>();
        public Verdict verdict = new Verdict();
        /** Marks the game keeps on it (announced, dismissed, confirmed, captured): bits, set by Base Finder. */
        public int flags;

        public boolean hasBox() { return minX != Integer.MAX_VALUE; }

        void include(int x, int y, int z) {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }

        /** Whether (x, y, z) is within {@code pad} blocks of this spot's box. */
        public boolean near(int x, int y, int z, int pad) {
            return hasBox() && x >= minX - pad && x <= maxX + pad && y >= minY - pad && y <= maxY + pad && z >= minZ - pad && z <= maxZ + pad;
        }
    }

    /**
     * Groups every trace nature can't explain into spots and judges each.
     * <ol>
     *   <li>Each trace is checked against nature: kinds that grow anywhere or in its height band are
     *   dropped, and so is anything a structure around its chunk makes (storage only past what the
     *   structure holds, judged per spot).</li>
     *   <li>Traces within 6 blocks across and 5 up or down of each other are linked; groups whose
     *   boxes come within 12 blocks across (8 up or down) are one spot. So a base's rooms come out as
     *   one spot, and litter scattered over a busy area stays as many small, weak ones instead of
     *   adding up to one big false one.</li>
     *   <li>Each spot is judged by {@link #score}; spawners are sorted into placed, unsure and natural
     *   (natural ones are their own finds, never bases); grown amethyst and kelp become their own
     *   finds and a note on any spot within 128 blocks.</li>
     * </ol>
     */
    public static List<Spot> spots(Map<Long, Facts> blocks, Map<Long, Facts> entities, Dim d) {
        Map<Long, EnumSet<Ctx>> ctxOf = new HashMap<>();
        List<Pt> pts = new ArrayList<>();
        collect(blocks, blocks, d, ctxOf, pts);
        collect(entities, blocks, d, ctxOf, pts);

        // holograms (stack counts floating over spawners and the like)
        List<int[]> holoPos = new ArrayList<>();
        List<String> holoText = new ArrayList<>();
        for (Facts f : entities.values()) {
            for (String h : f.holograms) {
                int at = h.lastIndexOf('@');
                int[] p = at < 0 ? null : xyz(h.substring(at + 1));
                if (p == null) continue;
                holoPos.add(p);
                holoText.add(h.substring(0, at));
            }
        }

        // spawners: placed and unsure ones are traces; natural ones are their own finds
        List<int[]> spPos = new ArrayList<>();
        List<String> spMob = new ArrayList<>(), spFlags = new ArrayList<>();
        List<Long> spChunk = new ArrayList<>();
        List<Integer> spDepth = new ArrayList<>();
        for (Map.Entry<Long, Facts> e : blocks.entrySet()) {
            for (String s : e.getValue().spawners) {
                int at = s.lastIndexOf('@');
                if (at < 0) continue;
                String rest = s.substring(at + 1);
                String[] parts = rest.split("#", -1);
                int[] p = xyz(parts[0]);
                if (p == null) continue;
                spPos.add(p);
                spMob.add(s.substring(0, at));
                spFlags.add(parts.length > 1 ? parts[1] : "");
                int depth = 30;
                if (parts.length > 2) {
                    try {
                        depth = Integer.parseInt(parts[2]);
                    } catch (NumberFormatException ignored) {
                    }
                }
                spDepth.add(depth);
                spChunk.add(e.getKey());
            }
        }
        List<Spot> natural = new ArrayList<>();
        Map<Long, String> mobAt = new HashMap<>();
        for (int i = 0; i < spPos.size(); i++) {
            int[] a = spPos.get(i);
            EnumSet<Ctx> ctx = contextsAt(blocks, spChunk.get(i), d, ctxOf);
            int cls = spawnerClass(spMob.get(i), spFlags.get(i), d, ctx);
            int near = 0;
            for (int j = 0; j < spPos.size(); j++) {
                if (i == j) continue;
                int[] b = spPos.get(j);
                int dist = Math.max(Math.abs(a[0] - b[0]), Math.max(Math.abs(a[1] - b[1]), Math.abs(a[2] - b[2])));
                if (dist <= 1) cls = SPAWNER_PLACED; // touching: never nature
                if (dist <= 4) near++;
            }
            if (near >= 2) cls = SPAWNER_PLACED; // three or more within a few blocks
            for (int h = 0; h < holoPos.size(); h++) {
                int[] p = holoPos.get(h);
                if (Math.abs(p[0] - a[0]) <= 2 && Math.abs(p[2] - a[2]) <= 2 && p[1] >= a[1] - 1 && p[1] <= a[1] + 4) {
                    cls = SPAWNER_PLACED; // a stack count floating over it: a server plugin's, for spawners players placed
                }
            }
            String mob = mobName(spMob.get(i));
            if (cls == SPAWNER_NATURAL) {
                Spot s = new Spot();
                s.include(a[0], a[1], a[2]);
                s.chunks.add(spChunk.get(i));
                s.centerX = s.anchorX = a[0];
                s.centerY = s.anchorY = a[1];
                s.centerZ = s.anchorZ = a[2];
                s.spots.add(new int[]{a[0], a[1], a[2], Kind.SPAWNER_NATURAL.ordinal()});
                s.verdict.type = Type.NATURAL_SPAWNER;
                s.verdict.confidence = 1;
                s.verdict.anchored = false;
                s.verdict.spawnerMobs.merge(mob, 1, Integer::sum);
                s.verdict.y = a[1];
                s.verdict.depth = spDepth.get(i);
                s.verdict.reasons.add(mob + " spawner in " + naturalHome(mobName(spMob.get(i)), d));
                natural.add(s);
                continue;
            }
            Kind k = cls == SPAWNER_PLACED ? Kind.SPAWNER_PLACED : Kind.SPAWNER_UNSURE;
            pts.add(new Pt(a[0], a[1], a[2], k, spDepth.get(i), 1, spChunk.get(i), false));
            mobAt.put(posKey(a), mob);
        }

        // link traces through a grid of cells the size of the link distance
        Map<Long, List<Integer>> cells = new HashMap<>();
        for (int i = 0; i < pts.size(); i++) {
            Pt p = pts.get(i);
            cells.computeIfAbsent(cell(Math.floorDiv(p.x(), LINK_H), Math.floorDiv(p.y(), LINK_V), Math.floorDiv(p.z(), LINK_H)), k -> new ArrayList<>()).add(i);
        }
        int[] parent = new int[pts.size()];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        // per cell: its box; everything in one cell is within the link distance
        Map<Long, int[]> cellBox = new HashMap<>();
        for (Map.Entry<Long, List<Integer>> e : cells.entrySet()) {
            List<Integer> l = e.getValue();
            int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (int i : l) {
                union(parent, l.get(0), i);
                Pt p = pts.get(i);
                box[0] = Math.min(box[0], p.x());
                box[1] = Math.min(box[1], p.y());
                box[2] = Math.min(box[2], p.z());
                box[3] = Math.max(box[3], p.x());
                box[4] = Math.max(box[4], p.y());
                box[5] = Math.max(box[5], p.z());
            }
            cellBox.put(e.getKey(), box);
        }
        for (Map.Entry<Long, List<Integer>> e : cells.entrySet()) {
            long c = e.getKey();
            int cx = cellX(c), cy = cellY(c), cz = cellZ(c);
            int[] a = cellBox.get(c);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long n = cell(cx + dx, cy + dy, cz + dz);
                        if (n <= c) continue;
                        int[] b = cellBox.get(n);
                        if (b == null) continue;
                        if (gap(a[0], a[3], b[0], b[3]) <= LINK_H && gap(a[1], a[4], b[1], b[4]) <= LINK_V && gap(a[2], a[5], b[2], b[5]) <= LINK_H)
                            union(parent, e.getValue().get(0), cells.get(n).get(0));
                    }
                }
            }
        }
        Map<Integer, List<Pt>> groups = new HashMap<>();
        for (int i = 0; i < pts.size(); i++) groups.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(pts.get(i));

        // groups close to each other are one place
        List<List<Pt>> gl = new ArrayList<>(groups.values());
        int n = gl.size();
        int[][] box = new int[n][];
        for (int i = 0; i < n; i++) {
            int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (Pt p : gl.get(i)) {
                b[0] = Math.min(b[0], p.x());
                b[1] = Math.min(b[1], p.y());
                b[2] = Math.min(b[2], p.z());
                b[3] = Math.max(b[3], p.x());
                b[4] = Math.max(b[4], p.y());
                b[5] = Math.max(b[5], p.z());
            }
            box[i] = b;
        }
        // only groups with something to them join up: a base's rooms do, litter scattered around a
        // busy area doesn't chain itself into one big false find
        boolean[] solid = new boolean[n];
        for (int i = 0; i < n; i++) solid[i] = substantial(gl.get(i));
        int[] gp = new int[n];
        for (int i = 0; i < n; i++) gp[i] = i;
        Map<Long, List<Integer>> coarse = new HashMap<>();
        for (int i = 0; i < n; i++) {
            int[] b = box[i];
            for (int x = Math.floorDiv(b[0], 32); x <= Math.floorDiv(b[3], 32); x++)
                for (int z = Math.floorDiv(b[2], 32); z <= Math.floorDiv(b[5], 32); z++)
                    coarse.computeIfAbsent(key(x, z), k -> new ArrayList<>()).add(i);
        }
        for (List<Integer> l : coarse.values()) {
            for (int i = 0; i < l.size(); i++) {
                for (int j = i + 1; j < l.size(); j++) {
                    if (!solid[l.get(i)] || !solid[l.get(j)]) continue;
                    int[] a = box[l.get(i)], b = box[l.get(j)];
                    if (gap(a[0], a[3], b[0], b[3]) <= MERGE_H && gap(a[1], a[4], b[1], b[4]) <= MERGE_V && gap(a[2], a[5], b[2], b[5]) <= MERGE_H)
                        union(gp, l.get(i), l.get(j));
                }
            }
        }
        Map<Integer, List<Pt>> places = new HashMap<>();
        for (int i = 0; i < n; i++) places.computeIfAbsent(find(gp, i), k -> new ArrayList<>()).addAll(gl.get(i));

        List<Spot> out = new ArrayList<>();
        for (List<Pt> place : places.values()) out.add(judge(place, blocks, entities, d, ctxOf, holoPos, holoText, mobAt));
        out.addAll(natural);

        // grown amethyst and kelp: someone spent time within 128 blocks
        for (Map.Entry<Long, Facts> e : blocks.entrySet()) {
            Facts f = e.getValue();
            double am = amethystHours(f), kh = kelpHours(f);
            if (am < 0 && kh < 0) continue;
            int x = f.budding > 0 ? (int) (f.budX / f.budding) : keyX(e.getKey()) * 16 + 8;
            int y = f.budding > 0 ? (int) (f.budY / f.budding) : 62;
            int z = f.budding > 0 ? (int) (f.budZ / f.budding) : keyZ(e.getKey()) * 16 + 8;
            Spot s = new Spot();
            s.chunks.add(e.getKey());
            s.include(x, y, z);
            s.centerX = s.anchorX = x;
            s.centerY = s.anchorY = y;
            s.centerZ = s.anchorZ = z;
            s.verdict.type = Type.ACTIVITY;
            s.verdict.amethystHours = am;
            s.verdict.kelpHours = kh;
            s.verdict.beesBusy = f.nests >= 2 && f.nestsFull * 2 >= f.nests;
            s.verdict.y = y;
            out.add(s);
            for (Spot b : out) {
                if (b.verdict.type == Type.ACTIVITY || b.verdict.type == Type.NATURAL_SPAWNER) continue;
                double dx = b.centerX - x, dz = b.centerZ - z;
                if (dx * dx + dz * dz > 128.0 * 128.0) continue;
                if (am > b.verdict.amethystHours) b.verdict.amethystHours = am;
                if (kh > b.verdict.kelpHours) b.verdict.kelpHours = kh;
            }
        }
        return out;
    }

    /** Whether a group of traces is more than litter: some storage, a valuable, a few sorts of furniture, a build, a farm. */
    private static boolean substantial(List<Pt> g) {
        double storage = 0, build = 0, farm = 0, villagers = 0;
        boolean valuable = false;
        java.util.Set<Kind> furniture = EnumSet.noneOf(Kind.class);
        for (Pt p : g) {
            Kind k = p.kind();
            switch (k) {
                case SHULKER -> storage += 4 * p.w();
                case CHEST_DOUBLE -> storage += 2 * p.w();
                case CHEST, BARREL, TRAPPED_CHEST, HIDDEN_STORAGE -> storage += p.w();
                case ENDER_CHEST -> storage += 0.5 * p.w();
                case SPAWNER_PLACED, SPAWNER_UNSURE, NETHERITE_BLOCK, BEACON, DIAMOND_BLOCK, EMERALD_BLOCK, DRAGON_EGG, CONDUIT -> valuable = true;
                case VILLAGER -> villagers += p.w();
                default -> {
                    if (k.group == Group.UTILITY) furniture.add(k);
                    else if (k.group == Group.BUILD) build += p.w();
                    else if (k.group == Group.FARM || k.group == Group.REDSTONE) farm += p.w();
                }
            }
        }
        return storage >= 3 || valuable || furniture.size() >= 3 || build >= 40 || farm >= 8 || villagers >= 3;
    }

    private static long posKey(int[] p) { return ((long) (p[0] & 0x3FFFFFF) << 38) | ((long) (p[2] & 0x3FFFFFF) << 12) | (p[1] & 0xFFF); }

    private static String mobName(String id) {
        String m = id.startsWith("minecraft:") ? id.substring(10) : id;
        return m.isEmpty() ? "empty" : m.replace('_', ' ');
    }

    private static String naturalHome(String mob, Dim d) {
        return switch (mob) {
            case "cave spider" -> "a mineshaft";
            case "silverfish" -> "a stronghold";
            case "blaze" -> "a nether fortress";
            case "magma cube" -> "a bastion";
            default -> "a dungeon";
        };
    }

    private static int[] xyz(String s) {
        String[] v = s.split(",");
        if (v.length != 3) return null;
        try {
            return new int[]{Integer.parseInt(v[0].trim()), Integer.parseInt(v[1].trim()), Integer.parseInt(v[2].trim())};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static EnumSet<Ctx> contextsAt(Map<Long, Facts> blocks, long key, Dim d, Map<Long, EnumSet<Ctx>> cache) {
        return cache.computeIfAbsent(key, k -> contexts(neighbourhood(blocks, k, 1), d, keyX(k) * 16 + 8, keyZ(k) * 16 + 8));
    }

    /** Every trace in {@code from} that nature can't explain, with how many blocks each stands for. */
    private static void collect(Map<Long, Facts> from, Map<Long, Facts> blocks, Dim d, Map<Long, EnumSet<Ctx>> ctxOf, List<Pt> out) {
        int di = d.ordinal();
        int[] stored = new int[K];
        for (Map.Entry<Long, Facts> e : from.entrySet()) {
            Facts f = e.getValue();
            if (f.nPoints == 0) continue;
            java.util.Arrays.fill(stored, 0);
            for (int i = 0; i < f.nPoints; i++) stored[pKind(f.points[i])]++;
            EnumSet<Ctx> ctx = contextsAt(blocks, e.getKey(), d, ctxOf);
            int bx = f.cx << 4, bz = f.cz << 4;
            for (int i = 0; i < f.nPoints; i++) {
                int p = f.points[i];
                int ki = pKind(p);
                if (ki >= K) continue;
                Kind k = KINDS[ki];
                if (!k.evidence()) continue;
                Spec s = k.spec[di];
                if (s.anywhere) continue;
                int y = pY(p);
                if ((s.bands & (1 << band(y))) != 0) continue;
                boolean explained = false;
                for (Ctx c : s.ctx) {
                    if (ctx.contains(c)) {
                        explained = true;
                        break;
                    }
                }
                if (explained && k.group != Group.STORAGE) continue; // a structure's own
                double w = Math.max(1.0, f.count(k) / (double) Math.max(1, stored[ki]));
                out.add(new Pt(bx + pLx(p), y, bz + pLz(p), k, pDepth(p), w, e.getKey(), explained));
            }
        }
    }

    /** Judges one place: what counts there, then {@link #score}, its type, how likely it's untouched, why. */
    private static Spot judge(List<Pt> pts, Map<Long, Facts> blocks, Map<Long, Facts> entities, Dim d, Map<Long, EnumSet<Ctx>> ctxOf,
                              List<int[]> holoPos, List<String> holoText, Map<Long, String> mobAt) {
        Spot s = new Spot();
        Verdict v = s.verdict;
        double[] explainedAmt = new double[K], below = new double[K];
        java.util.Set<Long> chunks = new java.util.LinkedHashSet<>();
        for (Pt p : pts) {
            int k = p.kind().ordinal();
            v.amount[k] += p.w();
            if (p.y() < 50) below[k] += p.w();
            if (p.explained()) explainedAmt[k] += p.w();
            chunks.add(p.chunk());
            s.include(p.x(), p.y(), p.z());
            if (p.kind() == Kind.SPAWNER_PLACED) v.placedSpawners++;
            else if (p.kind() == Kind.SPAWNER_UNSURE) v.unsureSpawners++;
            if (p.kind() == Kind.SPAWNER_PLACED || p.kind() == Kind.SPAWNER_UNSURE) {
                String mob = mobAt.get(posKey(new int[]{p.x(), p.y(), p.z()}));
                if (mob != null) v.spawnerMobs.merge(mob, 1, Integer::sum);
            }
        }
        s.chunks.addAll(chunks);
        // structures around the place: storage only counts past what they hold
        EnumSet<Ctx> ctx = EnumSet.noneOf(Ctx.class);
        for (long c : chunks) ctx.addAll(contextsAt(blocks, c, d, ctxOf));
        v.contexts = ctx;
        for (Kind k : KINDS) {
            int i = k.ordinal();
            if (explainedAmt[i] <= 0) continue;
            int allowance = 0;
            for (Ctx c : k.spec[d.ordinal()].ctx) if (ctx.contains(c)) allowance += c.allowance;
            double take = Math.min(explainedAmt[i], allowance);
            if (take <= 0) continue;
            double fracBelow = v.amount[i] > 0 ? below[i] / v.amount[i] : 0;
            v.amount[i] -= take;
            below[i] = Math.max(0, below[i] - take * fracBelow);
        }
        // something nature never makes there
        boolean anchored = v.placedSpawners + v.unsureSpawners > 0;
        for (Kind k : KINDS) {
            int i = k.ordinal();
            double total = v.amount[i];
            if (total < 0.5 || !k.evidence()) continue;
            if (k.dec == ALWAYS || (k.dec < 0 && below[i] >= -k.dec - 1e-9) || (k.dec > 1 && total >= k.dec)
                    || (DEC_ANY.containsKey(k) && total >= DEC_ANY.get(k))) anchored = true;
        }
        v.anchored = anchored;
        // depth and height: the middle of the items (walls and fields only if there's nothing else)
        List<Pt> items = new ArrayList<>();
        for (Pt p : pts) if (!bulk(p.kind())) items.add(p);
        List<Pt> base = items.isEmpty() ? pts : items;
        int[] depths = new int[base.size()], ys = new int[base.size()];
        long sx = 0, sy = 0, sz = 0;
        for (int i = 0; i < base.size(); i++) {
            Pt p = base.get(i);
            depths[i] = p.depth();
            ys[i] = p.y();
            sx += p.x();
            sy += p.y();
            sz += p.z();
        }
        java.util.Arrays.sort(depths);
        java.util.Arrays.sort(ys);
        v.depth = depths[depths.length / 2];
        v.y = ys[ys.length / 2];
        s.centerX = (int) Math.floorDiv(sx, base.size());
        s.centerY = (int) Math.floorDiv(sy, base.size());
        s.centerZ = (int) Math.floorDiv(sz, base.size());
        // the blocks that gave it away
        List<Pt> sorted = new ArrayList<>(pts);
        sorted.sort((a, b) -> importance(b.kind()) - importance(a.kind()));
        Pt top = sorted.get(0);
        s.anchorX = top.x();
        s.anchorY = top.y();
        s.anchorZ = top.z();
        for (int i = 0; i < sorted.size() && s.spots.size() < 96; i++) {
            Pt p = sorted.get(i);
            s.spots.add(new int[]{p.x(), p.y(), p.z(), p.kind().ordinal()});
        }
        // notes from its chunks
        for (long c : chunks) {
            for (Map<Long, Facts> m : List.of(blocks, entities)) {
                Facts f = m.get(c);
                if (f == null) continue;
                addCapped(s.signs, f.signs, 8);
                addCapped(s.heads, f.heads, 8);
                addCapped(s.frameItems, f.frameItems, 16);
                addCapped(s.players, f.players, 8);
                v.beesBusy |= f.nests >= 2 && f.nestsFull * 2 >= f.nests;
            }
            Facts f = blocks.get(c);
            if (f != null && f.beaconsLit > 0 && v.a(Kind.BEACON) >= 1) v.rare.add("lit beacon");
        }
        for (int h = 0; h < holoPos.size(); h++) {
            int[] p = holoPos.get(h);
            if (s.near(p[0], p[1], p[2], 3) && s.holograms.size() < 6) s.holograms.add(holoText.get(h));
        }
        score(v, d);
        int span = Math.max(s.maxX - s.minX, s.maxZ - s.minZ);
        v.type = v.anchored ? type(v, span) : Type.TRACES;
        for (Kind k : new Kind[]{Kind.NETHERITE_BLOCK, Kind.BEACON, Kind.DIAMOND_BLOCK, Kind.EMERALD_BLOCK, Kind.DRAGON_EGG, Kind.ANCIENT_DEBRIS,
                Kind.HEAVY_CORE, Kind.CONDUIT, Kind.IRON_BLOCK, Kind.GOLD_BLOCK}) {
            int c = v.n(k);
            if (c > 0) v.rare.add(k.count(c));
        }
        v.raid = raidScore(v, pts);
        v.ungriefed = ungriefed(v, s.signs);
        v.raided = v.anchored && v.ungriefed < 0.3 && v.type != Type.STASH && v.type != Type.SPAWNERS;
        reasons(v, d);
        return s;
    }

    private static void addCapped(List<String> to, List<String> from, int cap) {
        for (String s : from) if (to.size() < cap && !to.contains(s)) to.add(s);
    }

    private static long cell(int x, int y, int z) { return ((long) (x & 0xFFFFFF) << 40) | ((long) (z & 0xFFFFFF) << 16) | (y & 0xFFFF); }

    private static int cellX(long c) { return (int) (c >>> 40) << 8 >> 8; }

    private static int cellZ(long c) { return (int) ((c >>> 16) & 0xFFFFFF) << 8 >> 8; }

    private static int cellY(long c) { return (int) (c & 0xFFFF) << 16 >> 16; }

    /** The empty space between two ranges (0 if they touch or overlap). */
    private static int gap(int a0, int a1, int b0, int b1) { return Math.max(0, Math.max(a0 - b1, b0 - a1)); }

    private static int find(int[] p, int i) {
        while (p[i] != i) {
            p[i] = p[p[i]];
            i = p[i];
        }
        return i;
    }

    private static void union(int[] p, int a, int b) {
        int ra = find(p, a), rb = find(p, b);
        if (ra != rb) p[ra] = rb;
    }

    // ------------------------------------------------------------------ words

    /** "6 shulker boxes, 14 double chests, 2 ender chests": the most telling first. */
    public static String summary(Verdict v, int max) {
        List<Kind> ks = new ArrayList<>();
        for (Kind k : KINDS) {
            if (v.amount[k.ordinal()] < 0.5 || k.group == Group.GRIEF || k == Kind.SPAWNER_PLACED || k == Kind.SPAWNER_UNSURE) continue;
            if (!k.evidence()) continue;
            ks.add(k);
        }
        ks.sort((a, b) -> {
            int c = importance(b) - importance(a);
            return c != 0 ? c : Double.compare(v.amount[b.ordinal()], v.amount[a.ordinal()]);
        });
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ks.size() && i < max; i++) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(ks.get(i).count(v.n(ks.get(i))));
        }
        return sb.toString();
    }

    /** "~3.5 h" style time ("4+ h" when a geode is fully grown). */
    public static String hours(double h) {
        if (h < 0) return "";
        if (Math.abs(h - AMETHYST_CAP_HOURS) < 1e-9) return Math.round(h) + "+ h";
        if (h < 1) return "~" + Math.max(5, Math.round(h * 60 / 5) * 5) + " min";
        if (h >= 20) return "20+ h";
        return "~" + (h < 10 ? String.format(Locale.ROOT, "%.1f", h) : Long.toString(Math.round(h))) + " h";
    }
}
