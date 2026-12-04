package dev.wraith.module.impl.player;

import dev.wraith.combat.Combat;
import dev.wraith.combat.InvUtil;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

/** While you mine, switches to the fastest tool in your hotbar, then back when you stop. */
public final class AutoTool extends Module {
    public final BooleanSetting switchBack = add(new BooleanSetting("Switch back", "Return to your previous slot when you stop mining", true));
    public final BooleanSetting keepWeapon = add(new BooleanSetting("Not from weapons", "Don't switch while you're holding a sword or axe (PvP)", true));

    public final BooleanSetting skipInstant = nitro(new BooleanSetting("Skip instant blocks",
            "Don't switch for blocks that break in one hit anyway (grass, flowers, torches)", true));
    public final NumberSetting saveTools = nitro(new NumberSetting("Save tools at",
            "Never pick a tool with this little durability left, so a good one isn't broken (0 = off)", 10, 0, 100, 1).suffix(" uses"));
    public final NumberSetting keepFor = nitro(new NumberSetting("Keep tool for",
            "Stay on the tool this long after you stop, for the next block (0 = switch back at once)", 300, 0, 1000, 50).suffix(" ms"));

    private int back = -1, toolSlot = -1;
    private long lastMined;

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
        BlockPos pos = mining ? ((BlockHitResult) mc.crosshairTarget).getBlockPos() : null;
        if (mining && skipInstant.get() && mc.world.getBlockState(pos).getHardness(mc.world, pos) == 0f) mining = false;
        int sel = p.getInventory().selectedSlot;
        if (back >= 0 && toolSlot >= 0 && sel != toolSlot && sel != back) { // (a switch can land a tick late: still on back is fine)
            back = -1; // you switched yourself: your choice stands
            toolSlot = -1;
        }
        if (!mining) {
            if (back >= 0 && System.currentTimeMillis() - lastMined < keepFor.getInt()) return; // the next block's likely right after
            if (back >= 0 && switchBack.get()) InvUtil.select(back);
            back = -1;
            toolSlot = -1;
            return;
        }
        lastMined = System.currentTimeMillis();
        if (back < 0 && keepWeapon.get() && Combat.isWeapon(p.getMainHandStack())) return;
        BlockState state = mc.world.getBlockState(pos);
        int cur = p.getInventory().selectedSlot;
        int best = cur;
        float bestSpeed = usable(p.getInventory().getStack(cur)) ? p.getInventory().getStack(cur).getMiningSpeedMultiplier(state) : 1f;
        for (int i = 0; i < 9; i++) {
            if (!usable(p.getInventory().getStack(i))) continue;
            float sp = p.getInventory().getStack(i).getMiningSpeedMultiplier(state);
            if (sp > bestSpeed + 0.01f) {
                bestSpeed = sp;
                best = i;
            }
        }
        if (best != cur) {
            if (back < 0) back = cur;
            InvUtil.select(best);
            toolSlot = best;
        }
    }

    /** Not a tool about to break (Save tools at). */
    private boolean usable(ItemStack s) {
        int keep = saveTools.getInt();
        return keep <= 0 || !s.isDamageable() || s.getMaxDamage() - s.getDamage() > keep;
    }

    @Override
    public void onWorldChange() {
        back = -1;
        toolSlot = -1;
    }
}
