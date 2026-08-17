package me.looky.hunter.command;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.player.PlayerData;
import me.looky.hunter.util.Scheduler;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class HunterCommand implements CommandExecutor, TabCompleter {

    private static final ChatColor TONE = ChatColor.of("#9E9E9E");
    private static final ChatColor VALUE = ChatColor.of("#FFFFFF");

    private static final String BAR = "─".repeat(38);

    private final HunterPlugin plugin;

    public HunterCommand(HunterPlugin plugin) {
        this.plugin = plugin;
    }

    private void line(CommandSender to, String text) {
        to.sendMessage(TONE + text);
    }

    private void field(CommandSender to, String name, String value) {
        to.sendMessage(TONE + "  " + name + "  " + VALUE + value);
    }

    private void header(CommandSender to, String title) {
        to.sendMessage(TONE + BAR);
        to.sendMessage(TONE + "  " + title);
        to.sendMessage(TONE + BAR);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(plugin.getConfig()
                .getString("alerts.permission", "hunter.alerts"))) {
            line(sender, "Нет доступа.");
            return true;
        }

        String sub = args.length == 0 ? "" : args[0].toLowerCase();
        switch (sub) {
            case "" -> status(sender);
            case "alerts" -> alerts(sender);
            case "info" -> info(sender, args);
            case "reload" -> reload(sender);
            default -> help(sender);
        }
        return true;
    }

    private void status(CommandSender sender) {
        header(sender, "Hunter " + plugin.getDescription().getVersion());
        field(sender, "Платформа  ", Scheduler.FOLIA ? "Folia" : "Bukkit / Paper");
        field(sender, "Сервер     ", Bukkit.getVersion());
        field(sender, "Игроков    ", String.valueOf(Bukkit.getOnlinePlayers().size()));
        field(sender, "Наказание  ", plugin.getConfig().getString("punish.badpunch.mode", "default"));
        field(sender, "Debug ", plugin.getConfig().getBoolean("debug", false) ? "включена" : "выключена");
        line(sender, BAR);
        line(sender, "  /hunter info <игрок>   нарушения игрока");
        line(sender, "  /hunter alerts         уведомления вкл/выкл");
        line(sender, "  /hunter reload         перечитать конфиг");
        line(sender, BAR);
    }

    private void help(CommandSender sender) {
        header(sender, "Hunter — команды");
        line(sender, "  /hunter                состояние");
        line(sender, "  /hunter info <игрок>   нарушения игрока");
        line(sender, "  /hunter alerts         уведомления вкл/выкл");
        line(sender, "  /hunter reload         перечитать конфиг");
        line(sender, BAR);
    }

    private void alerts(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            line(sender, "Только для игрока.");
            return;
        }
        boolean on = plugin.getAlertManager().toggleAlerts(player);
        header(sender, "Уведомления");
        field(sender, "Состояние  ", on ? "включены" : "выключены");
        line(sender, BAR);
    }

    private void info(CommandSender sender, String[] args) {
        if (args.length < 2) {
            line(sender, "Укажите игрока: /hunter info <игрок>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            line(sender, "Игрок не в сети.");
            return;
        }

        PlayerData data = plugin.getDataManager().get(target);
        header(sender, "Нарушения - " + target.getName());

        Map<String, Integer> vl = data.getViolationSnapshot();
        if (vl.isEmpty()) {
            line(sender, "  Нарушений нет.");
        } else {
            vl.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .forEach(e -> field(sender, pad(e.getKey()), String.valueOf(e.getValue())));
        }
        line(sender, BAR);
        field(sender, "Клиентский тик", String.valueOf(data.tickEndSeen ? "точный (1.21.2+)" : "по движению"));
        field(sender, "Подтв. тик    ", String.valueOf(data.lastAckedTick));
        line(sender, BAR);
    }


    private void reload(CommandSender sender) {
        plugin.reloadConfig();
        header(sender, "Конфигурация");
        line(sender, "  Перечитана");
        line(sender, BAR);
    }

    private static String pad(String s) {
        return s.length() >= 20 ? s : s + " ".repeat(20 - s.length());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : new String[]{"info", "alerts", "reload"}) {
                if (s.startsWith(args[0].toLowerCase())) out.add(s);
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("info")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(args[1].toLowerCase())) out.add(p.getName());
            }
        }
        return out;
    }
}
