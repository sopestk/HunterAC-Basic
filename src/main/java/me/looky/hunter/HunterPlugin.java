package me.looky.hunter;

import me.looky.hunter.alert.AlertManager;
import me.looky.hunter.listener.DamageListener;
import me.looky.hunter.player.DataManager;
import me.looky.hunter.tracker.EntityTracker;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

public final class HunterPlugin extends JavaPlugin {

    private static HunterPlugin instance;

    private DataManager dataManager;
    private EntityTracker entityTracker;
    private AlertManager alertManager;
    private me.looky.hunter.net.PacketEventsBridge peBridge;

    private boolean peLoaded = false;

    @Override
    public void onLoad() {
        try {
            com.github.retrooper.packetevents.PacketEvents.setAPI(
                    io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder.build(this));
            com.github.retrooper.packetevents.PacketEvents.getAPI().load();
            peLoaded = true;
        } catch (Throwable t) {
            getLogger().warning("[net] PacketEvents не инициализирован: " + t);
        }
    }

    @Override
    public void onEnable() {
        instance = this;

        if (Edition.BASIC && me.looky.hunter.util.Scheduler.FOLIA) {
            getLogger().severe("Hunter Basic не поддерживает Folia. Нужна полная версия.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        saveDefaultConfig();

        this.alertManager = new AlertManager(this);
        this.dataManager = new DataManager(this);
        this.entityTracker = new EntityTracker(this);

        Bukkit.getPluginManager().registerEvents(dataManager, this);

        Bukkit.getPluginManager().registerEvents(new DamageListener(this), this);
        me.looky.hunter.net.HunterRouter router = new me.looky.hunter.net.HunterRouter(this);
        if (!peLoaded) {
            getLogger().severe("PacketEvents не загрузился — перехват пакетов не работает.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        try {
            com.github.retrooper.packetevents.PacketEvents.getAPI().init();
            this.peBridge = new me.looky.hunter.net.PacketEventsBridge(this, router);
            this.peBridge.register();
        } catch (Throwable t) {
            getLogger().severe("PacketEvents подключить не удалось: " + t);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        entityTracker.start();

        var command = getCommand("hunter");
        if (command != null) {
            var executor = new me.looky.hunter.command.HunterCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }

        me.looky.hunter.metrics.MetricsService.start(this);


    }

    @Override
    public void onDisable() {
        if (peBridge != null) {
            peBridge.unregister();
            try {
                com.github.retrooper.packetevents.PacketEvents.getAPI().terminate();
            } catch (Throwable ignored) {
            }
        }
        if (entityTracker != null) entityTracker.stop();
    }

    public static HunterPlugin get() {
        return instance;
    }

    public DataManager getDataManager() {
        return dataManager;
    }

    public EntityTracker getEntityTracker() {
        return entityTracker;
    }



    public AlertManager getAlertManager() {
        return alertManager;
    }

}
