package me.looky.hunter.player;

import me.looky.hunter.HunterPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class DataManager implements Listener {

    private final HunterPlugin plugin;
    private final Map<UUID, PlayerData> data = new ConcurrentHashMap<>();

    public DataManager(HunterPlugin plugin) {
        this.plugin = plugin;
    }

    public PlayerData get(Player player) {
        return data.computeIfAbsent(player.getUniqueId(), k -> new PlayerData(plugin, player));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        get(event.getPlayer());

        plugin.getEntityTracker().trackPlayer(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.getEntityTracker().untrackPlayer(event.getPlayer());
        data.remove(event.getPlayer().getUniqueId());
    }
}
