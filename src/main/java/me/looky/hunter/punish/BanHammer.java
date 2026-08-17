package me.looky.hunter.punish;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.player.PlayerData;
import me.looky.hunter.util.Scheduler;
import org.bukkit.Bukkit;

import java.util.ArrayDeque;
import java.util.Deque;

public final class BanHammer {

    private final HunterPlugin plugin;
    private final PlayerData data;

    private final Deque<Long> hits = new ArrayDeque<>();
    private volatile boolean fired = false;

    public BanHammer(HunterPlugin plugin, PlayerData data) {
        this.plugin = plugin;
        this.data = data;
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("punish.banhammer.enabled", false);
    }

    private int requiredVl() {
        return Math.max(1, plugin.getConfig().getInt("punish.banhammer.vl", 20));
    }

    private long windowMs() {
        return Math.max(1, plugin.getConfig().getLong("punish.banhammer.time", 300)) * 1000L;
    }

    private String mode() {
        return plugin.getConfig().getString("punish.banhammer.mode", "all").trim().toLowerCase();
    }

    private boolean counts(String category) {
        String mode = mode();
        if (mode.equals("simulation")) return category.endsWith("Simulation");
        if (mode.equals("deterministic")) return category.endsWith("| Simulation");
        return true;
    }

    public synchronized void onFlag(String checkName, String category) {
        if (!enabled() || fired) return;
        if (!counts(category)) return;

        long now = System.currentTimeMillis();
        long cutoff = now - windowMs();
        while (!hits.isEmpty() && hits.peekFirst() < cutoff) hits.pollFirst();
        hits.addLast(now);

        if (plugin.getConfig().getBoolean("debug", false)) {
            plugin.getLogger().info(String.format(
                    "[banhammer] %s | %s (%s) -> %d/%d за %d сек",
                    data.getPlayer().getName(), checkName, category,
                    hits.size(), requiredVl(), windowMs() / 1000));
        }

        if (hits.size() < requiredVl()) return;

        fired = true;
        hits.clear();
        execute();
    }

    private void execute() {
        String raw = plugin.getConfig().getString("punish.banhammer.cmd",
                "ban %player% Hunter | Combat cheating");
        String name = data.getPlayer().getName();
        String command = raw.replace("%player%", name)
                .replace("%vl%", String.valueOf(requiredVl()));
        if (command.startsWith("/")) command = command.substring(1);

        String finalCommand = command;
        Scheduler.global(plugin, () -> {
            plugin.getLogger().info("[banhammer] " + name + " -> /" + finalCommand);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), finalCommand);
        });
    }
}
