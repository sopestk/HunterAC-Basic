package me.looky.hunter.alert;

import me.looky.hunter.HunterPlugin;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AlertManager {

    private static final Pattern HEX = Pattern.compile("&#([A-Fa-f0-9]{6})");

    private static final String TONE = "&#9E9E9E", VALUE = "&#FFFFFF";
    private static final String SIMULATION = "&#8B1A1A", RSIMULATION = "&#E23A3A", STATIC = "&#F5E27A";

    private static final String DEFAULT_FORMAT =
            TONE + "[" + VALUE + "Hunter" + TONE + "] " + VALUE + "%player% "
                    + TONE + "нарушил %category% " + TONE + "(" + VALUE + "%check%" + TONE + ") "
                    + TONE + "VL " + VALUE + "%vl% " + TONE + "| (%info%)";

    private final HunterPlugin plugin;

    public AlertManager(HunterPlugin plugin) {
        this.plugin = plugin;
    }

    public void broadcast(Player suspect, String check, String category, int vl, String info) {
        String raw = plugin.getConfig().getString("alerts.format", DEFAULT_FORMAT);
        String cat = category == null ? "Other" : category;

        String message = colorize(raw
                .replace("%player%", suspect.getName())
                .replace("%category%", categoryColor(cat) + cat)
                .replace("%check%", check)
                .replace("%vl%", String.valueOf(vl))
                .replace("%info%", info == null ? "" : info));

        String permission = plugin.getConfig().getString("alerts.permission", "hunter.alerts");

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!online.hasPermission(permission)) continue;
            if (muted.contains(online.getUniqueId())) continue;
            me.looky.hunter.util.Scheduler.forEntity(plugin, online, () -> online.sendMessage(message));
        }
        if (plugin.getConfig().getBoolean("alerts.broadcast-to-console", true)) {
            me.looky.hunter.util.Scheduler.global(plugin,
                    () -> Bukkit.getConsoleSender().sendMessage(message));
        }
    }

    private static String categoryColor(String category) {
        if (category.endsWith("RSimulation")) return RSIMULATION;
        if (category.endsWith("Simulation")) return SIMULATION;
        if (category.endsWith("Static")) return STATIC;
        return TONE;
    }

    private static String colorize(String text) {
        Matcher matcher = HEX.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(out, ChatColor.of("#" + matcher.group(1)).toString());
        }
        matcher.appendTail(out);
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', out.toString());
    }

    private final java.util.Set<java.util.UUID> muted =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    public boolean toggleAlerts(Player player) {
        if (muted.remove(player.getUniqueId())) return true;
        muted.add(player.getUniqueId());
        return false;
    }

    public boolean alertsEnabled(Player player) {
        return !muted.contains(player.getUniqueId());
    }
}
