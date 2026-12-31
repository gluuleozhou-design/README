package dev.aegis.anticheat.alert;

import dev.aegis.anticheat.check.Text;
import dev.aegis.anticheat.violation.Flag;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextColor;

/** Lays a flag out for chat. */
final class AlertFormatter {

    private AlertFormatter() {
    }

    static Component format(Flag flag) {
        Component headline = Theme.tagged(Component.text()
            .append(Theme.accent(flag.playerName()))
            .append(Theme.muted(" flagged for "))
            .append(Theme.text(flag.check().displayName()))
            .append(Component.text(" (" + flag.check().category().label() + ")", Theme.EMERALD))
            .build());
        Component reason = Theme.field("Reason", flag.reason());
        Component numbers = Component.text()
            .append(Theme.field("Ping", flag.ping() + "ms", pingColor(flag.ping())))
            .append(Theme.separator())
            .append(Theme.field("TPS", Text.format("%.1f", flag.tps()), tpsColor(flag.tps())))
            .append(Theme.separator())
            .append(Theme.field("VL", String.valueOf(flag.violationLevel()), levelColor(flag.violationLevel())))
            .build();
        Component data = Component.text("Data: ", Theme.DIM).append(Component.text(flag.details(), Theme.MUTED));
        Component state = Component.text("State: ", Theme.DIM).append(Component.text(flag.context(), Theme.MUTED));
        return Component.text()
            .append(headline).appendNewline()
            .append(reason).appendNewline()
            .append(numbers).appendNewline()
            .append(data).appendNewline()
            .append(state)
            .hoverEvent(HoverEvent.showText(hover(flag)))
            .clickEvent(ClickEvent.suggestCommand("/aegis info " + flag.playerName()))
            .build();
    }

    private static Component hover(Flag flag) {
        return Component.text()
            .append(Theme.accent(flag.check().displayName())).appendNewline()
            .append(Theme.muted(flag.check().summary())).appendNewline()
            .append(Theme.field("Position", flag.location())).appendNewline()
            .append(Theme.field("Setting", "checks.yml > " + flag.check().id())).appendNewline()
            .append(Component.text("Click for /aegis info " + flag.playerName(), Theme.EMERALD))
            .build();
    }

    static TextColor pingColor(int ping) {
        return ping < 120 ? Theme.HIGHLIGHT : ping < 250 ? Theme.WARNING : Theme.DANGER;
    }

    static TextColor tpsColor(double tps) {
        return tps >= 18.0 ? Theme.HIGHLIGHT : tps >= 15.0 ? Theme.WARNING : Theme.DANGER;
    }

    static TextColor levelColor(int level) {
        return level < 5 ? Theme.HIGHLIGHT : level < 15 ? Theme.WARNING : Theme.DANGER;
    }
}
