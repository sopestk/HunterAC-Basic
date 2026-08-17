package me.looky.hunter.util;

import me.looky.hunter.HunterPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class Scheduler {

    public static final boolean FOLIA = detect();

    private static Object globalScheduler;
    private static Object asyncScheduler;
    private static Method globalExecute;
    private static Method globalRunAtFixedRate;
    private static Method globalCancelTasks;
    private static Method asyncCancelTasks;
    private static Method entityGetScheduler;
    private static Method entityRun;
    private static Method entityRunAtFixedRate;
    private static Method taskCancel;

    static {
        if (FOLIA) {
            try {
                globalScheduler = Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
                asyncScheduler = Bukkit.class.getMethod("getAsyncScheduler").invoke(null);

                Class<?> global = globalScheduler.getClass();
                Class<?> plugin = org.bukkit.plugin.Plugin.class;
                globalExecute = find(global, "execute", plugin, Runnable.class);
                globalRunAtFixedRate = find(global, "runAtFixedRate",
                        plugin, Consumer.class, long.class, long.class);
                globalCancelTasks = find(global, "cancelTasks", plugin);
                asyncCancelTasks = find(asyncScheduler.getClass(), "cancelTasks", plugin);

                entityGetScheduler = Entity.class.getMethod("getScheduler");
                Class<?> entitySched = Class.forName("io.papermc.paper.threadedregions.scheduler.EntityScheduler");
                entityRun = find(entitySched, "run", plugin, Consumer.class, Runnable.class);
                entityRunAtFixedRate = find(entitySched, "runAtFixedRate",
                        plugin, Consumer.class, Runnable.class, long.class, long.class);
                taskCancel = Class.forName("io.papermc.paper.threadedregions.scheduler.ScheduledTask")
                        .getMethod("cancel");
            } catch (Throwable t) {
                globalScheduler = null;
            }
        }
    }

    private static Method find(Class<?> owner, String name, Class<?>... params) {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                for (Class<?> iface : c.getInterfaces()) {
                    try {
                        Method m = iface.getMethod(name, params);
                        m.setAccessible(true);
                        return m;
                    } catch (NoSuchMethodException ignored2) {

                    }
                }
            }
        }
        return null;
    }

    private static boolean detect() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static boolean folia() {
        return FOLIA && globalScheduler != null;
    }

    private Scheduler() {
    }

    public static void global(HunterPlugin plugin, Runnable task) {
        if (folia()) {
            try {
                globalExecute.invoke(globalScheduler, plugin, task);
                return;
            } catch (Throwable ignored) {

            }
        }
        Bukkit.getScheduler().runTask(plugin, task);
    }

    public static void forEntity(HunterPlugin plugin, Entity entity, Runnable task) {
        if (folia()) {
            try {
                Object sched = entityGetScheduler.invoke(entity);
                Consumer<Object> wrapper = t -> task.run();
                entityRun.invoke(sched, plugin, wrapper, null);
                return;
            } catch (Throwable ignored) {

            }
        }
        Bukkit.getScheduler().runTask(plugin, task);
    }

    public static Task repeatingGlobal(HunterPlugin plugin, Runnable task, long periodTicks) {
        if (folia()) {
            try {
                Consumer<Object> wrapper = t -> task.run();
                Object handle = globalRunAtFixedRate.invoke(
                        globalScheduler, plugin, wrapper, periodTicks, periodTicks);
                return wrap(handle);
            } catch (Throwable ignored) {

            }
        }
        var handle = Bukkit.getScheduler().runTaskTimer(plugin, task, periodTicks, periodTicks);
        return handle::cancel;
    }

    public static Task repeatingForPlayer(HunterPlugin plugin, Player player,
                                          Runnable task, long periodTicks) {
        if (folia()) {
            try {
                Object sched = entityGetScheduler.invoke(player);
                Consumer<Object> wrapper = t -> task.run();
                Object handle = entityRunAtFixedRate.invoke(
                        sched, plugin, wrapper, null, periodTicks, periodTicks);
                return wrap(handle);
            } catch (Throwable ignored) {

            }
        }
        var handle = Bukkit.getScheduler().runTaskTimer(plugin, task, periodTicks, periodTicks);
        return handle::cancel;
    }

    private static Task wrap(Object handle) {
        if (handle == null) return () -> { };
        return () -> {
            try {
                taskCancel.invoke(handle);
            } catch (Throwable ignored) {

            }
        };
    }

    public static void cancelAll(HunterPlugin plugin) {
        if (folia()) {
            try {
                globalCancelTasks.invoke(globalScheduler, plugin);
                asyncCancelTasks.invoke(asyncScheduler, plugin);
                return;
            } catch (Throwable ignored) {

            }
        }
        Bukkit.getScheduler().cancelTasks(plugin);
    }

    @FunctionalInterface
    public interface Task {
        void cancel();
    }

    public static List<LivingEntity> nearbyLiving(Player player, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : player.getNearbyEntities(radius, radius, radius)) {
            if (e instanceof LivingEntity living) out.add(living);
        }
        return out;
    }
}
