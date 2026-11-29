import dev.wraith.combat.FightMath;
import dev.wraith.combat.SwordMath;
import dev.wraith.model.Doctrine;
import dev.wraith.model.Intent;
import dev.wraith.model.Mind;

import java.lang.reflect.Method;

/**
 * Offline checks of the models' gamesense ({@link Mind}) and of what each doctrine changes in the
 * pure decision maths (FightMath, SwordMath). No Minecraft needed:
 * <pre>
 *   javac -d out src/main/java/dev/wraith/model/{Mind,Doctrine,Intent}.java \
 *       src/main/java/dev/wraith/combat/{FightMath,SwordMath,BlastMath}.java tools/ModelTest.java
 *   java -cp out ModelTest
 * </pre>
 * Prints a decision table per model at the end.
 */
public final class ModelTest {
    static int pass, fail;

    static void check(String what, boolean ok) {
        if (ok) pass++;
        else fail++;
        System.out.println((ok ? "  ok   " : "  FAIL ") + what);
    }

    static Doctrine doc(String name) throws Exception {
        Method m = Doctrine.class.getDeclaredMethod(name);
        m.setAccessible(true);
        return (Doctrine) m.invoke(null);
    }

    static final String[] NAMES = {"nexus", "sentinel", "revenant", "oblivion"};

    static Mind mind(String name) throws Exception {
        Mind m = new Mind();
        m.use(doc(name));
        return m;
    }

    /** A fresh read: both healthy, totems in hand, 4 blocks apart, nothing threatening. */
    static Mind.Read read(int tick) {
        Mind.Read r = new Mind.Read();
        r.tick = tick;
        r.engaged = true;
        r.foe = "them";
        r.dist = 4;
        return r;
    }

    /** Runs {@code ticks} ticks of the same situation; returns the intent at the end. */
    static Intent run(Mind m, int from, int ticks, java.util.function.Consumer<Mind.Read> set) {
        for (int i = 0; i < ticks; i++) {
            Mind.Read r = read(from + i);
            set.accept(r);
            m.tick(r);
        }
        return m.intent();
    }

    public static void main(String[] a) throws Exception {
        System.out.println("Mind: reading the fight");

        // Nexus changes nothing: no lean in any situation, the original 30-tick chain
        Mind nx = mind("nexus");
        float maxLean = 0;
        for (int i = 0; i < 200; i++) {
            Mind.Read r = read(i);
            r.myHp = 4 + (i % 17);
            r.theirHp = 2 + (i % 19);
            r.theirTotem = i % 3 != 0;
            r.threat = i % 7;
            if (i == 50) nx.theyPopped("them", i);
            nx.tick(r);
            maxLean = Math.max(maxLean, Math.abs(nx.lean()));
        }
        check("Nexus never leans (max |lean| " + maxLean + ")", maxLean == 0f);
        check("Nexus keeps the 30-tick chain", nx.chainTicks() == 30);

        // Sentinel regroups at half health and stays until it's back to three quarters
        Mind se = mind("sentinel");
        Intent i1 = run(se, 0, 5, r -> { r.myHp = 10; r.theirHp = 18; });
        Intent i2 = run(se, 5, 5, r -> { r.myHp = 14; r.theirHp = 18; });
        Intent i3 = run(se, 10, 5, r -> { r.myHp = 16; r.theirHp = 18; });
        check("Sentinel at 10 HP regroups (" + i1 + ")", i1 == Intent.REGROUP);
        check("Sentinel at 14 HP is still regrouping (" + i2 + ")", i2 == Intent.REGROUP);
        check("Sentinel at 16 HP is back in (" + i3 + ")", i3 != Intent.REGROUP);
        Mind ob = mind("oblivion");
        Intent o1 = run(ob, 0, 5, r -> { r.myHp = 10; r.theirHp = 18; });
        check("Oblivion at 10 HP keeps pressing (" + o1 + ")", o1 == Intent.PRESSURE);
        Intent o2 = run(mind("oblivion"), 0, 5, r -> { r.myHp = 3; r.theirHp = 18; });
        check("Oblivion at 3 HP regroups (" + o2 + ")", o2 == Intent.REGROUP);

        // safety: one blast from dead with no totem in hand: survive, for every model, at once
        for (String n : NAMES) {
            Mind m = mind(n);
            run(m, 0, 10, r -> { r.theirHp = 3; r.theirTotem = false; }); // all in (or pressing)
            Intent s = run(m, 10, 1, r -> { r.theirHp = 3; r.theirTotem = true; r.myTotem = false; r.myHp = 6; r.threat = 7; });
            check(n + ": lethal threat with no totem in hand -> survive at once (" + s + ")", s == Intent.SURVIVE);
        }
        // a kill on the table with a totem in hand: Oblivion trades the totem, Sentinel shelters
        Intent ok = run(mind("oblivion"), 0, 3, r -> { r.theirHp = 3; r.theirTotem = false; r.myHp = 6; r.threat = 7; r.mySpares = 3; });
        Intent sk = run(mind("sentinel"), 0, 3, r -> { r.theirHp = 3; r.theirTotem = false; r.myHp = 6; r.threat = 7; r.mySpares = 3; });
        check("Oblivion stays all in for the kill with a totem to spare (" + ok + ")", ok == Intent.ALL_IN);
        check("Sentinel shelters instead (" + sk + ")", sk == Intent.SURVIVE);

        // all in through totems: Oblivion goes for it at 12 HP if it's no lower; Revenant waits for an empty hand
        Intent oa = run(mind("oblivion"), 0, 3, r -> { r.theirHp = 11; r.myHp = 15; });
        Intent ra = run(mind("revenant"), 0, 3, r -> { r.theirHp = 11; r.myHp = 15; });
        check("Oblivion all in at 11 HP through their totem (" + oa + ")", oa == Intent.ALL_IN);
        check("Revenant presses instead (" + ra + ")", ra == Intent.PRESSURE);

        // their re-totem, learned: pop -> hand empty -> totem back after 4, 5, 4 ticks
        Mind rv = mind("revenant");
        int t = 0;
        for (int pop = 0; pop < 3; pop++) {
            int gap = pop == 1 ? 5 : 4;
            rv.theyPopped("them", t);
            for (int k = 0; k <= 30; k++) {
                final int kk = k;
                Mind.Read r = read(t + k);
                r.theirTotem = kk >= gap;
                if (kk == 1) check("pop " + pop + ": chain open, kill window while their hand is empty", rv.intent() == Intent.CHAIN || rv.intent() == Intent.ALL_IN);
                rv.tick(r);
            }
            t += 200;
        }
        float learned = rv.foe().retotem;
        check("learned re-totem ~4.3 ticks (" + learned + ")", Math.abs(learned - 4.3f) < 0.8f);
        check("Revenant chain = max(18, re-totem + 8) = " + rv.chainTicks(), rv.chainTicks() == 18);
        Mind slow = mind("revenant");
        for (int pop = 0; pop < 4; pop++) {
            slow.theyPopped("them", pop * 200);
            for (int k = 0; k <= 40; k++) {
                Mind.Read r = read(pop * 200 + k);
                r.theirTotem = k >= 16;
                slow.tick(r);
            }
        }
        check("a slow re-totemer (16 ticks) keeps Revenant's chain open longer (" + slow.chainTicks() + " ticks)", slow.chainTicks() >= 22);
        Mind sslow = mind("sentinel");
        for (int pop = 0; pop < 4; pop++) {
            sslow.theyPopped("them", pop * 200);
            for (int k = 0; k <= 40; k++) {
                Mind.Read r = read(pop * 200 + k);
                r.theirTotem = k >= 16;
                sslow.tick(r);
            }
        }
        check("Sentinel's chain is capped short (" + sslow.chainTicks() + " ticks)", sslow.chainTicks() <= 22);

        // spam clickers: their swings well short of charge make trades cheap
        Mind sp = mind("revenant");
        for (int k = 0; k < 40; k++) {
            Mind.Read r = read(k);
            r.theySwung = k % 4 == 0;
            r.swingCharge = 0.35f;
            sp.tick(r);
        }
        check("spam read (" + sp.foe().spam + ")", sp.foe().spam > 0.6f);
        check("Revenant trades a spam clicker at 90% of their health", sp.tradeOk(18f, 20f));
        Mind disc = mind("revenant");
        for (int k = 0; k < 40; k++) {
            Mind.Read r = read(k);
            r.theySwung = k % 13 == 0;
            r.swingCharge = 1f;
            disc.tick(r);
        }
        check("but not a disciplined clicker at 90%", !disc.tradeOk(18f, 20f));
        check("Sentinel won't trade even at +40%", !mind("sentinel").tradeOk(14f, 10f));
        check("Oblivion trades from 80% of their health", mind("oblivion").tradeOk(16f, 20f));

        // momentum and pressure
        Mind mo = mind("nexus");
        for (int k = 0; k < 40; k++) {
            Mind.Read r = read(k);
            r.theirHp = 20 - k * 0.3f;
            mo.tick(r);
        }
        check("dealing damage -> positive momentum (" + mo.momentum() + ")", mo.momentum() > 0.5f);
        check("Oblivion presses even when it's even", run(mind("oblivion"), 0, 3, r -> { }) == Intent.PRESSURE);
        check("Nexus holds when it's even", run(mind("nexus"), 0, 3, r -> { }) == Intent.HOLD);
        check("Sentinel punishes someone eating", run(mind("sentinel"), 0, 3, r -> r.theyEat = true) == Intent.PUNISH);

        // a runner: backing off fast while behind -> the aggressive models go after them
        Mind rn = mind("revenant");
        for (int k = 0; k < 12; k++) {
            Mind.Read r = read(k);
            r.dist = 5 + k * 0.25;
            r.closing = -0.25;
            r.theirHp = 9;
            r.myHp = 16;
            rn.tick(r);
        }
        check("Revenant reads a runner and presses (" + rn.intent() + ", " + rn.why() + ")", rn.running() && rn.intent().ordinal() >= Intent.PRESSURE.ordinal());

        // hysteresis: Oblivion keeps an all in for its dwell, then calms down
        Mind dw = mind("oblivion");
        run(dw, 0, 2, r -> { r.theirHp = 3; r.theirTotem = false; });
        Intent kept = run(dw, 2, 10, r -> { r.theirHp = 20; r.myHp = 20; r.theirTotem = true; });
        Intent later = run(dw, 12, 30, r -> { r.theirHp = 20; r.myHp = 20; r.theirTotem = true; });
        check("Oblivion keeps all in for its dwell (" + kept + ")", kept == Intent.ALL_IN);
        check("then drops back to pressure (" + later + ")", later == Intent.PRESSURE);

        // ------------------------------------------------------------------ what the doctrines change
        System.out.println("\nCrystal Bot's judgement with each model's lean (FightMath)");
        // a blast that does 6 to them and 5 to you: both on 16, both holding totems, 2 spares
        double[] leanFor = new double[4];
        for (int i = 0; i < 4; i++) {
            Mind m = mind(NAMES[i]);
            run(m, 0, 3, r -> { r.myHp = 16; r.theirHp = 16; });
            leanFor[i] = m.lean();
        }
        String[] verdict = new String[4];
        for (int i = 0; i < 4; i++) {
            double agg = FightMath.aggression(1, 16, 10, true, false, 16, 10, true, 2, false);
            agg = Math.max(0, Math.min(1, agg + leanFor[i]));
            FightMath.Stance st = FightMath.stance(16, true, 16, true, 2, agg, 5, 10, 1.5, 7, true, false, false, 6);
            Double v = FightMath.value(st, 6f, 4.5f, 1, false);
            verdict[i] = v == null ? "skip" : "take";
            System.out.printf("  %-9s lean %+.2f  aggression %.2f  min dmg %.1f  max self %.1f  ratio %.2f -> %s%n",
                    NAMES[i], leanFor[i], agg, st.minDamage(), st.maxSelf(), st.ratio(), verdict[i]);
        }
        check("a 6-for-4.5 trade: Sentinel skips it", verdict[1].equals("skip"));
        check("Oblivion takes it", verdict[3].equals("take"));

        System.out.println("\nSword Bot's spacing with each model's caution (SwordMath)");
        // the room it leaves grows with caution (as Sword Bot works it out: their ping's margin x sqrt(caution))
        int[][] sc = {{42, 4, 1}, {36, 3, 1}}; // distance x10, your hit ready in, theirs ready in
        String[][] said = new String[2][4];
        for (int k = 0; k < sc.length; k++) {
            System.out.printf("  %.1f blocks apart, your sword ready in %d ticks, theirs in %d:%n", sc[k][0] / 10.0, sc[k][1], sc[k][2]);
            for (int i = 0; i < 4; i++) {
                SwordMath.SpacingInput in = new SwordMath.SpacingInput();
                in.dist = sc[k][0] / 10.0;
                in.myReady = sc[k][1];
                in.theirReady = sc[k][2];
                in.hitDist = 3.15;
                in.caution = doc(NAMES[i]).caution;
                in.safeDist = 3.1 + 0.45 * Math.sqrt(in.caution);
                int mv = SwordMath.plan(in).move();
                said[k][i] = mv > 0 ? "in" : mv < 0 ? "back" : "hold";
                System.out.printf("    %-9s caution %.2f -> %s%n", NAMES[i], in.caution, said[k][i]);
            }
        }
        check("4.2 apart, theirs ready first: Sentinel holds its ground while Oblivion walks in", said[0][1].equals("hold") && said[0][3].equals("in"));
        check("3.6 apart: Sentinel backs out of their reach, Oblivion holds it", said[1][1].equals("back") && !said[1][3].equals("back"));

        // ------------------------------------------------------------------ the same moment, four models
        System.out.println("\nThe same moment, four models (intent after a second of it)");
        String[] labels = {"You 10 HP, them 18", "They're on 11, holding a totem (you 15)", "They're eating a gapple",
                "Their next blast could pop you, they're on 3 with no totem", "Even fight, nothing happening"};
        java.util.List<java.util.function.Consumer<Mind.Read>> sits = java.util.List.of(
                r -> { r.myHp = 10; r.theirHp = 18; },
                r -> { r.myHp = 15; r.theirHp = 11; },
                r -> r.theyEat = true,
                r -> { r.myHp = 6; r.threat = 7; r.theirHp = 3; r.theirTotem = false; r.mySpares = 3; },
                r -> { });
        for (int k = 0; k < labels.length; k++) {
            StringBuilder sb = new StringBuilder(String.format("  %-58s", labels[k]));
            for (String n : NAMES) sb.append(String.format("%-10s", run(mind(n), 0, 20, sits.get(k)).title));
            System.out.println(sb);
        }
        StringBuilder ch = new StringBuilder(String.format("  %-58s", "Chain after a pop (they re-totem in 4-5 ticks)"));
        for (String n : NAMES) {
            Mind m = mind(n);
            for (int pop = 0; pop < 3; pop++) {
                m.theyPopped("them", pop * 100);
                for (int k2 = 0; k2 <= 20; k2++) {
                    Mind.Read r = read(pop * 100 + k2);
                    r.theirTotem = k2 >= 4 + pop % 2;
                    m.tick(r);
                }
            }
            ch.append(String.format("%-10s", m.chainTicks() + " ticks"));
        }
        System.out.println(ch);

        System.out.println("\n" + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
