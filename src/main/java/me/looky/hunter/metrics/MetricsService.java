package me.looky.hunter.metrics;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.util.Scheduler;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.DrilldownPie;
import org.bstats.charts.SimplePie;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public final class MetricsService {

    public static final int PLUGIN_ID = 33287;

    private static final String[] CHECK_KEYS = {
            "rsimulation",
            "simulation"
    };

    private MetricsService() {
    }

    public static void start(HunterPlugin plugin) {
        try {
            Metrics metrics = new Metrics(plugin, PLUGIN_ID);

            metrics.addCustomChart(new SimplePie("platform",
                    () -> Scheduler.FOLIA ? "Folia" : "Bukkit/Paper"));

            metrics.addCustomChart(new SimplePie("punish_mode",
                    () -> plugin.getConfig().getString("punish.badpunch.mode", "default")));

            metrics.addCustomChart(new SimplePie("punish_silent",
                    () -> String.valueOf(plugin.getConfig().getBoolean("punish.badpunch.silent", false))));

            metrics.addCustomChart(new SimplePie("debug_telemetry",
                    () -> plugin.getConfig().getBoolean("debug", false) ? "on" : "off"));

            metrics.addCustomChart(new SimplePie("checks_enabled",
                    () -> String.valueOf(countEnabled(plugin))));

            metrics.addCustomChart(new DrilldownPie("disabled_checks", () -> {
                Map<String, Map<String, Integer>> out = new HashMap<>();
                for (String key : CHECK_KEYS) {
                    if (!plugin.getConfig().getBoolean("checks." + key + ".enabled", true)) {
                        Map<String, Integer> entry = new LinkedHashMap<>();
                        entry.put(key, 1);
                        out.put("disabled", merge(out.get("disabled"), entry));
                    }
                }
                if (out.isEmpty()) {
                    Map<String, Integer> entry = new LinkedHashMap<>();
                    entry.put("none", 1);
                    out.put("all enabled", entry);
                }
                return out;
            }));

        } catch (Throwable t) {
            plugin.getLogger().warning("bStats не запустился: " + t.getMessage());
        }
    }

    private static Map<String, Integer> merge(Map<String, Integer> existing, Map<String, Integer> add) {
        if (existing == null) return add;
        existing.putAll(add);
        return existing;
    }

    private static int countEnabled(HunterPlugin plugin) {
        int n = 0;
        for (String key : CHECK_KEYS) {
            if (plugin.getConfig().getBoolean("checks." + key + ".enabled", true)) n++;
        }
        return n;
    }
}
