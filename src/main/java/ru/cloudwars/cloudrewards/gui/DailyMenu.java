package ru.cloudwars.cloudrewards.gui;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import ru.cloudwars.cloudrewards.config.ConfigManager;
import ru.cloudwars.cloudrewards.config.DailyConfig;
import ru.cloudwars.cloudrewards.daily.DailyService;
import ru.cloudwars.cloudrewards.storage.Storage;
import ru.cloudwars.cloudrewards.util.ItemUtil;
import ru.cloudwars.cloudrewards.util.TextUtil;

import java.util.List;
import java.util.Map;

/** Меню /daily: слоты 10–16 — семь дней наград, остальное — светло-серое стекло. */
public final class DailyMenu {

    private static final int FIRST_SLOT = 10;
    private static final int LAST_SLOT = 16;

    private DailyMenu() {
    }

    public static Inventory build(ConfigManager config, DailyService daily, Player player) {
        ConfigurationSection section = config.section("gui.daily");
        if (section == null) section = config.config().createSection("gui.daily");

        Component title = TextUtil.mm(section.getString("title",
                "<!italic><bold><" + DailyService.ACCENT + ">ЕЖЕДНЕВНЫЕ НАГРАДЫ</bold>"));
        int size = section.getInt("size", 27);
        GuiHolder holder = new GuiHolder(GuiHolder.Kind.DAILY, size, title);
        Inventory inventory = holder.getInventory();

        fillDecor(inventory, size, section.getConfigurationSection("filler"));

        Storage.DailyState state = daily.state(player.getUniqueId());
        boolean ready = daily.canClaim(player);
        boolean claimedToday = state.day().equals(state.lastClaimedDay());
        int minutes = daily.minutesLeft(player);

        for (int slot = FIRST_SLOT; slot <= LAST_SLOT; slot++) {
            int index = slot - FIRST_SLOT;
            DailyConfig.Day day = daily.config().day(index);
            if (day == null) continue;
            inventory.setItem(slot, dayItem(section, daily, player, day, state, ready, claimedToday, minutes));
        }
        return inventory;
    }

    private static void fillDecor(Inventory inventory, int size, ConfigurationSection filler) {
        String material = filler == null ? "LIGHT_GRAY_STAINED_GLASS_PANE"
                : filler.getString("material", "LIGHT_GRAY_STAINED_GLASS_PANE");
        String name = filler == null ? " " : filler.getString("name", " ");
        ItemStack pane = ItemUtil.stack(material, 1);
        ItemUtil.decorate(pane, name, List.of());
        for (int i = 0; i < size; i++) {
            inventory.setItem(i, pane.clone());
        }
    }

    private static ItemStack dayItem(ConfigurationSection section, DailyService daily, Player player,
                                     DailyConfig.Day day, Storage.DailyState state,
                                     boolean ready, boolean claimedToday, int minutes) {
        int index = day.number() - 1;
        boolean obtained = index < state.claimed();
        boolean readyNow = ready && !obtained && !claimedToday && index == state.claimed();

        String templateName;
        List<String> templateLore;
        if (readyNow) {
            ConfigurationSection readySection = section.getConfigurationSection("ready-minecart");
            templateName = readySection == null ? "<#FCD34D><bold>▸ ЗАБРАТЬ НАГРАДУ</bold>" : readySection.getString("name", "");
            templateLore = readySection == null ? List.of() : readySection.getStringList("lore");
            if (templateLore.isEmpty()) templateLore = defaultLore();
        } else if (obtained) {
            ConfigurationSection claimed = section.getConfigurationSection("claimed-minecart");
            templateName = claimed == null ? "<#6EE7B7><bold>✓ {icon_name}</bold>" : claimed.getString("name", "");
            templateLore = claimed == null ? List.of() : claimed.getStringList("lore");
            if (templateLore.isEmpty()) templateLore = List.of("<!italic><#94A3B8>Следующая награда — завтра</#94A3B8>");
        } else {
            ConfigurationSection locked = section.getConfigurationSection("minecart");
            templateName = locked == null ? "<!italic><#94A3B8>{icon_name}</#94A3B8>" : locked.getString("name", "");
            templateLore = locked == null ? List.of() : locked.getStringList("lore");
            if (templateLore.isEmpty()) templateLore = defaultLore();
        }

        String material = readyNow ? "CHEST_MINECART" : "MINECART";
        ConfigurationSection itemSection = readyNow ? section.getConfigurationSection("ready-minecart")
                : obtained ? section.getConfigurationSection("claimed-minecart")
                : section.getConfigurationSection("minecart");
        if (itemSection != null) {
            material = itemSection.getString("material", material);
        }

        // Привилегию видно всем: право влияет только на выдачу, не на оформление.
        String premium = day.premium().label();
        String status = status(index, state, readyNow, claimedToday, minutes);
        Map<String, Object> vars = TextUtil.vars(
                "day", day.number(),
                "icon_name", day.iconName(),
                "normal", day.normal().label(),
                "premium", premium,
                "premium_label", DailyService.PREMIUM_LABEL,
                "minutes", minutes,
                "required", daily.config().requiredMinutes(),
                "status", status,
                "claimed", state.claimed());

        ItemStack item = ItemUtil.stack(material, 1);
        ItemUtil.decorate(item,
                TextUtil.replace(templateName, vars),
                templateLore.stream().map(line -> TextUtil.replace(line, vars)).toList());
        return item;
    }

    private static String status(int index, Storage.DailyState state,
                                 boolean readyNow, boolean claimedToday, int minutes) {
        if (readyNow) return "<#FCD34D><bold>▸ Можно забрать — /daily</bold></#FCD34D>";
        if (index < state.claimed()) return "<#6EE7B7>✓ Награда получена</#6EE7B7>";
        if (claimedToday) return "<#94A3B8>Сегодня награда уже получена</#94A3B8>";
        if (index == state.claimed() && minutes > 0) {
            return "<#94A3B8>Осталось <white>" + minutes + "</white> мин. до награды</#94A3B8>";
        }
        if (index > state.claimed()) return "<#64748B>Следующий день</#64748B>";
        return "<" + DailyService.ACCENT + ">Все награды получены</" + DailyService.ACCENT + ">";
    }

    private static List<String> defaultLore() {
        return List.of(
                "<!italic><gray>Обычная: <white>{normal}</white></gray>",
                "<!italic><gray>{premium_label}: <white>{premium}</white></gray>",
                "",
                "<!italic>{status}");
    }
}
