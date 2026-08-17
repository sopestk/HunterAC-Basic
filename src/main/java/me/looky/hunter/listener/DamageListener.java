package me.looky.hunter.listener;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.player.PlayerData;
import me.looky.hunter.punish.BadPunch;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

public final class DamageListener implements Listener {

    private final HunterPlugin plugin;

    public DamageListener(HunterPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {

        if (event.getDamager() instanceof Player) {
            Player attacker = (Player) event.getDamager();
            PlayerData data = plugin.getDataManager().get(attacker);
            if (data != null) {
                BadPunch bp = data.badPunch;
                if (bp.consumeNullify()) {

                    event.setDamage(0.0);
                    return;
                }
                if (bp.mode() == BadPunch.Mode.FRENZY) {
                    bp.recordDamageDealt(event.getFinalDamage());
                }
            }
        }

        if (event.getEntity() instanceof Player) {
            Player victim = (Player) event.getEntity();
            PlayerData data = plugin.getDataManager().get(victim);
            if (data == null) return;
            BadPunch bp = data.badPunch;
            if (bp.mode() != BadPunch.Mode.FRENZY) return;

            double bonus = bp.frenzyBonus();
            if (bonus > 0) {
                event.setDamage(event.getDamage() + bonus);
            }
        }
    }
}
