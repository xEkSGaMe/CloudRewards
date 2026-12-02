package ru.cloudwars.cloudrewards.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import ru.cloudwars.cloudrewards.config.MessageService;
import ru.cloudwars.cloudrewards.daily.DailyService;
import ru.cloudwars.cloudrewards.gui.MenuService;

public final class DailyCommand implements CommandExecutor {

    private final MessageService messages;
    private final MenuService menus;
    private final DailyService daily;

    public DailyCommand(MessageService messages, MenuService menus, DailyService daily) {
        this.messages = messages;
        this.menus = menus;
        this.daily = daily;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "player-only");
            return true;
        }
        if (!player.hasPermission(DailyService.PERMISSION)) {
            messages.send(player, "no-permission");
            return true;
        }
        menus.openDaily(player);
        return true;
    }
}
