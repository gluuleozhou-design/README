package dev.aegis.anticheat.check;

import dev.aegis.anticheat.check.combat.AimSnapCheck;
import dev.aegis.anticheat.check.combat.AimStepCheck;
import dev.aegis.anticheat.check.combat.AttackRhythmCheck;
import dev.aegis.anticheat.check.combat.ClickRateCheck;
import dev.aegis.anticheat.check.combat.ItemUseAttackCheck;
import dev.aegis.anticheat.check.combat.MultiTargetCheck;
import dev.aegis.anticheat.check.combat.NoSwingCheck;
import dev.aegis.anticheat.check.combat.OffTargetCheck;
import dev.aegis.anticheat.check.combat.ReachCheck;
import dev.aegis.anticheat.check.combat.ThroughWallCheck;
import dev.aegis.anticheat.check.interaction.ActionSequenceCheck;
import dev.aegis.anticheat.check.interaction.BlockAimCheck;
import dev.aegis.anticheat.check.interaction.BlockFaceCheck;
import dev.aegis.anticheat.check.interaction.BlockReachCheck;
import dev.aegis.anticheat.check.interaction.ContainerActionCheck;
import dev.aegis.anticheat.check.interaction.FastBreakCheck;
import dev.aegis.anticheat.check.interaction.InventoryMoveCheck;
import dev.aegis.anticheat.check.movement.DirectionCheck;
import dev.aegis.anticheat.check.movement.FastFallCheck;
import dev.aegis.anticheat.check.movement.FlyCheck;
import dev.aegis.anticheat.check.movement.JumpCheck;
import dev.aegis.anticheat.check.movement.NoFallCheck;
import dev.aegis.anticheat.check.movement.SpeedCheck;
import dev.aegis.anticheat.check.movement.SprintCheck;
import dev.aegis.anticheat.check.movement.StepCheck;
import dev.aegis.anticheat.check.packet.DuplicateStateCheck;
import dev.aegis.anticheat.check.packet.InvalidPitchCheck;
import dev.aegis.anticheat.check.packet.MultiMoveCheck;
import dev.aegis.anticheat.check.packet.PacketOrderCheck;
import dev.aegis.anticheat.check.packet.TimerCheck;
import java.util.List;

/** The list of checks AEGIS ships with. A new check is added here and in checks.yml. */
public final class Checks {

    private Checks() {
    }

    public static List<Check<?>> create() {
        return List.of(
            new SpeedCheck(),
            new FlyCheck(),
            DirectionCheck.inAir(),
            DirectionCheck.onGround(),
            new FastFallCheck(),
            new JumpCheck(),
            new StepCheck(),
            new NoFallCheck(),
            new SprintCheck(),

            new ReachCheck(),
            new OffTargetCheck(),
            new MultiTargetCheck(),
            new ThroughWallCheck(),
            new NoSwingCheck(),
            new ItemUseAttackCheck(),
            new AimSnapCheck(),
            new AimStepCheck(),
            AttackRhythmCheck.clicking(),
            new ClickRateCheck(),
            AttackRhythmCheck.cooldown(),

            new BlockReachCheck(),
            new BlockAimCheck(),
            new BlockFaceCheck(),
            new FastBreakCheck(),
            new InventoryMoveCheck(),
            new ContainerActionCheck(),
            new ActionSequenceCheck(),

            new TimerCheck(),
            new MultiMoveCheck(),
            new PacketOrderCheck(),
            new InvalidPitchCheck(),
            new DuplicateStateCheck());
    }
}
