package ru.cloudwars.cloudrewards.listener;

import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import ru.cloudwars.cloudrewards.config.ConfigManager;
import ru.cloudwars.cloudrewards.config.MessageService;
import ru.cloudwars.cloudrewards.daily.DailyService;
import ru.cloudwars.cloudrewards.gui.GuiHolder;
import ru.cloudwars.cloudrewards.gui.MenuService;
import ru.cloudwars.cloudrewards.mission.MissionService;
import ru.cloudwars.cloudrewards.reward.ExchangeService;
import ru.cloudwars.cloudrewards.reward.RewardService;

import java.util.List;

public final class GuiListener implements Listener {

    private final ConfigManager config;
    private final MessageService messages;
    private final MenuService menus;
    private final MissionService missions;
    private final RewardService rewards;
    private final ExchangeService exchange;
    private final DailyService daily;

    public GuiListener(ConfigManager config, MessageService messages, MenuService menus,
                       MissionService missions, RewardService rewards, ExchangeService exchange,
                       DailyService daily) {
        this.config = config;
        this.messages = messages;
        this.menus = menus;
        this.missions = missions;
        this.rewards = rewards;
        this.exchange = exchange;
        this.daily = daily;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        GuiHolder holder = menus.holderOf(event.getInventory());
        if (holder == null) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getClick() != ClickType.LEFT) return;

        messages.sound(player, "click", Sound.UI_BUTTON_CLICK);
        int slot = event.getSlot();

        if (holder.kind() == GuiHolder.Kind.MAIN) {
            ConfigurationSection section = config.section("gui.main");
            if (slot == section.getInt("items.missions.slot", -1)) {
                rewards.claimAll(player);
                menus.openMissions(player);
            } else if (slot == section.getInt("items.exchange.slot", -1)) {
                exchange.exchange(player);
            }
            return;
        }

        if (holder.kind() == GuiHolder.Kind.DAILY) {
            // Слоты 10–16 — семь дней наград; клик по любому из них пытается забрать текущую.
            if (slot >= 10 && slot <= 16) daily.claim(player);
            return;
        }

        ConfigurationSection section = config.section("gui.missions");
        ConfigurationSection slots = section.getConfigurationSection("slots");
        for (String key : List.of("normal-1", "hard", "normal-2")) {
            if (slot != slots.getInt(key, -1)) continue;
            if (!missions.isUnlocked(player.getUniqueId(), key)) {
                messages.send(player, "mission-locked");
                messages.sound(player, "fail", Sound.BLOCK_NOTE_BLOCK_BASS);
                return;
            }
            rewards.claimSlot(player, key);
            return;
        }
        if (slot == slots.getInt("back", -1)) menus.openMain(player);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (menus.holderOf(event.getInventory()) != null) event.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (menus.holderOf(event.getInventory()) != null) {
            menus.close(event.getPlayer().getUniqueId(), event.getInventory());
        }
    }
}
