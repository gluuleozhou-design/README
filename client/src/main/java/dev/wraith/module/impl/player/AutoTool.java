package dev.wraith.module.impl.player;

import dev.wraith.combat.Combat;
import dev.wraith.combat.InvUtil;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

/** While you mine, switches to the fastest tool in your hotbar, then back when you stop. */
public final class AutoTool extends Module {
    public final BooleanSetting switchBack = add(new BooleanSetting("Switch back", "Return to your previous slot when you stop mining", true));
    public final BooleanSetting keepWeapon = add(new BooleanSetting("Not from weapons", "Don't switch while you're holding a sword or axe (PvP)", true));

    private int back = -1;

    public AutoTool() {
        super("Auto Tool", "Switches to the best tool while you mine", Category.PLAYER);
        icon(Icon.PICKAXE);
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null || mc.currentScreen != null) return;
        boolean mining = (dev.wraith.combat.Keys.held(mc.options.attackKey) || mc.interactionManager.isBreakingBlock()) && mc.crosshairTarget instanceof BlockHitResult bhr
                && mc.crosshairTarget.getType() == HitResult.Type.BLOCK && !p.isCreative();
        if (!mining) {
            if (back >= 0 && switchBack.get()) InvUtil.select(back);
            back = -1;
            return;
        }
        if (back < 0 && keepWeapon.get() && Combat.isWeapon(p.getMainHandStack())) return;
        BlockState state = mc.world.getBlockState(((BlockHitResult) mc.crosshairTarget).getBlockPos());
        int cur = p.getInventory().selectedSlot;
        int best = cur;
        float bestSpeed = p.getInventory().getStack(cur).getMiningSpeedMultiplier(state);
        for (int i = 0; i < 9; i++) {
            float sp = p.getInventory().getStack(i).getMiningSpeedMultiplier(state);
            if (sp > bestSpeed + 0.01f) {
                bestSpeed = sp;
                best = i;
            }
        }
        if (best != cur) {
            if (back < 0) back = cur;
            InvUtil.select(best);
        }
    }

    @Override
    public void onWorldChange() { back = -1; }
}
