package dev.wraith.hook;

import dev.wraith.WraithClient;
import dev.wraith.combat.Combat;
import dev.wraith.module.impl.combat.CrystalOptimizer;
import dev.wraith.module.impl.combat.Reach;
import dev.wraith.util.Log;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;

/**
 * Installs the reflect edition's pure-Java hooks (everything that isn't a render-pipeline feature;
 * those are in {@link dev.wraith.hook.agent}). Called once from {@code WraithClient} at the end of
 * init, after the module manager exists.
 * <ul>
 *   <li>Input: {@link InputHook} is installed on the first client tick, when the window is up.</li>
 *   <li>Packets: {@link PacketHook} joins the Netty pipeline on connect.</li>
 *   <li>Attacks: Fabric's {@link AttackEntityCallback} drives the sprint/charge read and the
 *       after-attack record (the old {@code ClientPlayerInteractionManager.attackEntity} hooks).</li>
 *   <li>Reach: an attribute modifier on the player's interaction-range attributes each tick, in
 *       place of overriding {@code getEntityInteractionRange} — purely client-side, as before.</li>
 * </ul>
 */
public final class Hooks {
    private Hooks() {}

    private static final Identifier REACH_ID = Identifier.of("wraith", "reach");
    private static final Identifier BLOCK_REACH_ID = Identifier.of("wraith", "block_reach");

    public static void install() {
        ClientTickEvents.START_CLIENT_TICK.register(client -> InputHook.install());
        ClientTickEvents.END_CLIENT_TICK.register(Hooks::applyReach);

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> PacketHook.onJoin(handler));

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (player == MinecraftClient.getInstance().player) {
                // Old attackEntity HEAD: the state a landed hit is judged by.
                Combat.sprintingIntoHit = player.isSprinting();
                Combat.chargeIntoHit = player.getAttackCooldownProgress(0.5f);
                // Old attackEntity TAIL: recorded a hair early (before the packet, same tick).
                WraithClient w = WraithClient.get();
                if (w != null && w.modules() != null) w.modules().get(CrystalOptimizer.class).onAttack(entity);
                Combat.onAttacked(entity);
            }
            return ActionResult.PASS; // never change the attack itself
        });

        Log.info("Wraith hooks installed (input, packets, attacks, reach)");
    }

    /** Extends the client player's reach by moving its interaction-range attributes, each tick. */
    private static void applyReach(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null) return;
        WraithClient w = WraithClient.get();
        if (w == null || w.modules() == null) return;
        Reach reach = w.modules().get(Reach.class);
        setRange(player.getAttributeInstance(EntityAttributes.ENTITY_INTERACTION_RANGE), REACH_ID, reach.reachOverride());
        setRange(player.getAttributeInstance(EntityAttributes.BLOCK_INTERACTION_RANGE), BLOCK_REACH_ID, reach.blockReachOverride());
    }

    private static void setRange(EntityAttributeInstance inst, Identifier id, double want) {
        if (inst == null) return;
        inst.removeModifier(id);
        // the mixin returned max(vanilla's range, ours): so lift only past the value every other
        // modifier already gives (creative's extra reach included), never on top of it
        double now = inst.getValue();
        if (want > now) {
            inst.addTemporaryModifier(new EntityAttributeModifier(id, want - now, EntityAttributeModifier.Operation.ADD_VALUE));
        }
    }
}
