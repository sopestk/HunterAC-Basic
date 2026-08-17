package me.looky.hunter.check;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.player.PlayerData;

public abstract class Check {

    protected final HunterPlugin plugin;
    protected final PlayerData data;
    private final String name;
    private final String configKey;

    protected double buffer = 0;

    protected Check(HunterPlugin plugin, PlayerData data, String name, String configKey) {
        this.plugin = plugin;
        this.data = data;
        this.name = name;
        this.configKey = configKey;
    }

    public String getName() {
        return name;
    }

    public String getCategory() {
        String pkg = getClass().getPackage() == null ? "" : getClass().getPackage().getName();
        String cat;
        if (pkg.endsWith(".reservesimulation")) cat = "RSimulation";
        else if (pkg.endsWith(".simulation")) cat = "Simulation";
        else if (pkg.endsWith(".statistical")) cat = "Static";
        else cat = "Other";
        return "Combat | " + cat;
    }

    public boolean isEnabled() {
        return isEnabled(configKey);
    }

    public boolean isEnabled(String subKey) {
        if (me.looky.hunter.Edition.BASIC) {
            return plugin.getConfig().getBoolean("checks." + sectionKey() + ".enabled", true);
        }
        return plugin.getConfig().getBoolean("checks." + subKey + ".enabled", true);
    }

    private String sectionKey() {
        String pkg = getClass().getPackage() == null ? "" : getClass().getPackage().getName();
        if (pkg.endsWith(".reservesimulation")) return "rsimulation";
        if (pkg.endsWith(".simulation")) return "simulation";
        return configKey;
    }

    protected boolean shouldCancel() {
        return false;
    }

    protected int alertVl() {
        return 1;
    }

    protected long evidenceWindowMs() {
        return 1500;
    }

    protected boolean flag(String info) {
        return flag(name, evidenceWindowMs(), shouldCancel(), info);
    }

    protected boolean flag(String subName, long evidenceMs, boolean cancel, String info) {
        int vl = data.addViolation(subName);
        if (vl >= alertVl()) {
            plugin.getAlertManager().broadcast(data.getPlayer(), subName, getCategory(), vl, info);
        }

        data.badPunch.onFlag(subName, evidenceMs);
        data.banHammer.onFlag(subName, getCategory());
        return cancel;
    }

    protected void bufferUp(double amount) {
        buffer += amount;
    }

    protected void bufferDown(double amount) {
        buffer = Math.max(0, buffer - amount);
    }

    public void onClientTickEnd() {
    }
}
