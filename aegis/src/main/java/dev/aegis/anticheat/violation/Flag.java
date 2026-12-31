package dev.aegis.anticheat.violation;

import dev.aegis.anticheat.check.CheckInfo;
import java.util.UUID;

/** One raised detection, exactly as it is shown and logged. */
public record Flag(
    long timeMillis,
    UUID playerId,
    String playerName,
    CheckInfo check,
    String reason,
    String details,
    String context,
    String location,
    int violationLevel,
    int ping,
    double tps
) {
}
