package me.looky.hunter.tracker;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.util.Scheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class EntityTracker {

    public record HitboxSnapshot(double x, double y, double z, double width, double height, long tick) {}

    private final HunterPlugin plugin;
    private final Map<Integer, Deque<HitboxSnapshot>> history = new ConcurrentHashMap<>();
    private final Map<Integer, LivingEntity> byId = new ConcurrentHashMap<>();
    private Scheduler.Task clock;

    private final Map<UUID, Scheduler.Task> playerTasks = new ConcurrentHashMap<>();
    private volatile long currentTick = 0;
    private int windowTicks = 20;

    private static final double SAMPLE_RADIUS = 16.0;

    public EntityTracker(HunterPlugin plugin) {
        this.plugin = plugin;
        this.windowTicks = Math.max(2, 20);
    }

    public void start() {

        clock = Scheduler.repeatingGlobal(plugin, this::clockTick, 1L);
    }

    public void stop() {
        if (clock != null) clock.cancel();
        playerTasks.values().forEach(Scheduler.Task::cancel);
        playerTasks.clear();
        history.clear();
    }

    public void trackPlayer(Player player) {
        if (!Scheduler.FOLIA) return;
        playerTasks.computeIfAbsent(player.getUniqueId(), id ->
                Scheduler.repeatingForPlayer(plugin, player, () -> samplePlayer(player), 1L));
    }

    public void untrackPlayer(Player player) {
        Scheduler.Task task = playerTasks.remove(player.getUniqueId());
        if (task != null) task.cancel();
    }

    private void clockTick() {
        currentTick++;

        if (!Scheduler.FOLIA) {
            for (World world : Bukkit.getWorlds()) {
                if (world.getPlayers().isEmpty()) continue;
                for (LivingEntity entity : world.getLivingEntities()) {
                    snapshot(entity);
                }
            }
            for (Player player : Bukkit.getOnlinePlayers()) {
                sendTransaction(player);
            }
        }

        if (currentTick % 200 == 0) {
            history.entrySet().removeIf(e -> {
                HitboxSnapshot last = e.getValue().peekLast();
                boolean stale = last == null || currentTick - last.tick() > windowTicks * 2L;
                if (stale) byId.remove(e.getKey());
                return stale;
            });
        }
    }

    private void samplePlayer(Player player) {
        if (!player.isOnline()) {
            untrackPlayer(player);
            return;
        }
        for (LivingEntity entity : Scheduler.nearbyLiving(player, SAMPLE_RADIUS)) {
            snapshot(entity);
        }
        snapshot(player);
        sendTransaction(player);
    }

    private void snapshot(LivingEntity entity) {
        Deque<HitboxSnapshot> deque =
                history.computeIfAbsent(entity.getEntityId(), k -> new ArrayDeque<>(windowTicks + 1));
        byId.put(entity.getEntityId(), entity);
        synchronized (deque) {
            HitboxSnapshot last = deque.peekLast();

            if (last != null && last.tick() == currentTick) return;
            deque.addLast(new HitboxSnapshot(
                    entity.getLocation().getX(),
                    entity.getLocation().getY(),
                    entity.getLocation().getZ(),
                    entity.getWidth(),
                    entity.getHeight(),
                    currentTick));
            while (deque.size() > windowTicks) deque.pollFirst();
        }
    }

    private void sendTransaction(Player player) {
        try {
            com.github.retrooper.packetevents.PacketEvents.getAPI().getPlayerManager().sendPacket(
                    player,
                    new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPing(
                            (int) currentTick));
        } catch (Throwable ignored) {
        }
    }

    public HitboxSnapshot[] getHistory(int entityId) {
        Deque<HitboxSnapshot> deque = history.get(entityId);
        if (deque == null) return new HitboxSnapshot[0];
        return deque.toArray(new HitboxSnapshot[0]);
    }

    public HitboxSnapshot[] getHistory(int entityId, long fromTick, long toTick) {
        HitboxSnapshot[] all = getHistory(entityId);
        int count = 0;
        for (HitboxSnapshot s : all) {
            if (s.tick() >= fromTick && s.tick() <= toTick) count++;
        }
        HitboxSnapshot[] result = new HitboxSnapshot[count];
        int i = 0;
        for (HitboxSnapshot s : all) {
            if (s.tick() >= fromTick && s.tick() <= toTick) result[i++] = s;
        }
        return result;
    }

    public LivingEntity getEntity(int entityId) {
        LivingEntity e = byId.get(entityId);
        return (e != null && e.isValid()) ? e : null;
    }

    public long getCurrentTick() {
        return currentTick;
    }
}
