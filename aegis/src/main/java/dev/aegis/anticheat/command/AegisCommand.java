package dev.aegis.anticheat.command;

import dev.aegis.anticheat.AegisPlugin;
import dev.aegis.anticheat.alert.AlertManager;
import dev.aegis.anticheat.alert.Theme;
import dev.aegis.anticheat.check.Check;
import dev.aegis.anticheat.check.CheckCategory;
import dev.aegis.anticheat.check.Text;
import dev.aegis.anticheat.data.PlayerData;
import dev.aegis.anticheat.violation.Flag;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

/** The /aegis command. */
public final class AegisCommand implements TabExecutor {

    private static final String ADMIN = "aegis.admin";

    private final AegisPlugin plugin;

    public AegisCommand(AegisPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
            case "" -> status(sender);
            case "alerts" -> alerts(sender);
            case "info" -> info(sender, args);
            case "checks" -> checks(sender);
            case "reload" -> reload(sender);
            default -> sender.sendMessage(Theme.tagged(Theme.text("Unknown command. Use /aegis to see what is available.")));
        }
        return true;
    }

    private void status(CommandSender sender) {
        sender.sendMessage(Theme.heading("AEGIS AntiCheat " + plugin.getPluginMeta().getVersion()));
        sender.sendMessage(line("Mode", "detection only, no punishments"));
        sender.sendMessage(line("Checks", plugin.checks().enabledCount() + " of " + plugin.checks().checks().size() + " enabled"));
        sender.sendMessage(line("Players monitored", String.valueOf(plugin.players().all().size())));
        sender.sendMessage(line("Flags since startup", String.valueOf(plugin.violations().totalFlags())));
        sender.sendMessage(line("Cost", Text.format("%.1f microseconds per player per tick", plugin.checks().averageMicros())));
        sender.sendMessage(line("TPS", Text.format("%.1f", Math.min(20.0, Bukkit.getTPS()[0]))));
        sender.sendMessage(usage("/aegis alerts", "switch your flag notifications on or off"));
        sender.sendMessage(usage("/aegis info <player>", "violation levels and recent flags"));
        sender.sendMessage(usage("/aegis checks", "all checks and whether they are enabled"));
        if (sender.hasPermission(ADMIN)) {
            sender.sendMessage(usage("/aegis reload", "reload the configuration"));
        }
    }

    private void alerts(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Theme.tagged(Theme.text("Console alerts are set with alerts.console in config.yml.")));
            return;
        }
        if (!player.hasPermission(AlertManager.PERMISSION)) {
            denied(sender, AlertManager.PERMISSION);
            return;
        }
        boolean on = plugin.alerts().toggle(player);
        sender.sendMessage(Theme.tagged(Theme.text("Alerts are now ")
            .append(on ? Theme.accent("on") : Component.text("off", Theme.DANGER)).append(Theme.text("."))));
    }

    private void info(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Theme.tagged(Theme.text("Usage: /aegis info <player>")));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        PlayerData data = target == null ? null : plugin.players().get(target);
        if (data == null) {
            sender.sendMessage(Theme.tagged(Theme.text("No player named " + args[1] + " is online.")));
            return;
        }
        sender.sendMessage(Theme.heading(target.getName()));
        sender.sendMessage(line("Client", target.getClientBrandName() == null ? "unknown" : target.getClientBrandName()));
        sender.sendMessage(line("Ping", target.getPing() + "ms"));
        List<Component> levels = levels(data);
        sender.sendMessage(Theme.accent("Violation levels"));
        if (levels.isEmpty()) {
            sender.sendMessage(Theme.muted("  none"));
        }
        levels.forEach(sender::sendMessage);
        sender.sendMessage(Theme.accent("Recent flags"));
        if (data.recentFlags().isEmpty()) {
            sender.sendMessage(Theme.muted("  none"));
        }
        long now = System.currentTimeMillis();
        for (Flag flag : data.recentFlags()) {
            sender.sendMessage(Component.text("  " + (now - flag.timeMillis()) / 1000 + "s ago ", Theme.CHARCOAL)
                .append(Theme.text(flag.check().displayName()))
                .append(Theme.muted(" " + flag.reason()))
                .hoverEvent(HoverEvent.showText(Theme.muted(flag.details() + "\n" + flag.context() + "\n" + flag.location()))));
        }
    }

    private List<Component> levels(PlayerData data) {
        List<Component> lines = new ArrayList<>();
        long now = System.currentTimeMillis();
        List<Check<?>> checks = plugin.checks().checks();
        for (int i = 0; i < checks.size(); i++) {
            Check<?> check = checks.get(i);
            int level = data.states()[i].violations(now, check.settings().violationDecaySeconds());
            if (level > 0) {
                lines.add(Theme.muted("  ").append(Theme.field(check.info().displayName() + " (" + check.info().category().label() + ")",
                    String.valueOf(level), Theme.WARNING)));
            }
        }
        return lines;
    }

    private void checks(CommandSender sender) {
        sender.sendMessage(Theme.heading(plugin.checks().checks().size() + " registered checks"));
        for (CheckCategory category : CheckCategory.values()) {
            sender.sendMessage(Theme.accent(category.label()));
            for (Check<?> check : plugin.checks().checks()) {
                if (check.info().category() == category) {
                    boolean enabled = check.settings().enabled();
                    sender.sendMessage(Component.text("  " + (enabled ? "ON  " : "OFF "), enabled ? Theme.EMERALD : Theme.DANGER)
                        .append(Theme.text(check.info().displayName()))
                        .append(Theme.muted(" - " + check.info().summary()))
                        .hoverEvent(HoverEvent.showText(Theme.field("Setting", "checks.yml > " + check.info().id()))));
                }
            }
        }
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission(ADMIN)) {
            denied(sender, ADMIN);
            return;
        }
        String problem = plugin.reloadConfiguration();
        sender.sendMessage(Theme.tagged(problem == null
            ? Theme.text("Configuration reloaded. " + plugin.checks().enabledCount() + " checks enabled.")
            : Component.text("Nothing was changed: " + problem, Theme.DANGER)));
        if (problem == null && !(sender instanceof ConsoleCommandSender)) { // the console has them in its log
            for (String warning : plugin.configuration().warnings()) {
                sender.sendMessage(Theme.tagged(Component.text(warning, Theme.DANGER)));
            }
        }
    }

    private static void denied(CommandSender sender, String permission) {
        sender.sendMessage(Theme.tagged(Component.text("You need the permission " + permission + " for this.", Theme.DANGER)));
    }

    private static Component line(String label, String value) {
        return Theme.muted("  ").append(Theme.field(label, value));
    }

    private static Component usage(String command, String description) {
        return Component.text("  " + command, Theme.EMERALD).append(Theme.muted(" - " + description));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("alerts", "info", "checks"));
            if (sender.hasPermission(ADMIN)) {
                options.add("reload");
            }
            options.removeIf(option -> !option.startsWith(args[0].toLowerCase(Locale.ROOT)));
            return options;
        }
        return args.length == 2 && args[0].equalsIgnoreCase("info") ? null : List.of(); // null completes player names
    }
}
