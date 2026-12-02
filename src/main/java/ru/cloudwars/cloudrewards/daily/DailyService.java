package ru.cloudwars.cloudrewards.daily;

import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import ru.cloudwars.cloudrewards.config.ConfigManager;
import ru.cloudwars.cloudrewards.config.DailyConfig;
import ru.cloudwars.cloudrewards.config.MessageService;
import ru.cloudwars.cloudrewards.gui.MenuService;
import ru.cloudwars.cloudrewards.reward.KeyGrantGateway;
import ru.cloudwars.cloudrewards.storage.Storage;
import ru.cloudwars.cloudrewards.util.ItemUtil;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Учёт наигранного времени за сутки и выдача 7 ежедневных наград. */
public final class DailyService {

    public static final String PERMISSION = "cloudrewards.command.daily";
    public static final String PREMIUM_PERMISSION = "cloudrewards.daily.premium";

    /** Точная раскраска слова PREMIUM из пользовательского &x-формата. */
    public static final String PREMIUM_LABEL =
            "<#D8E4E6>P<#D9E5E6>R<#DAE6E6>E<#DCE7E6>M<#DDE7E6>I<#DEE8E6>U<#DFE9E6>M";

    /** Монотонный фирменный цвет ежедневных наград. */
    public static final String ACCENT = "#2DD4BF";

    private final JavaPlugin plugin;
    private final ConfigManager config;
    private final DailyConfig dailyConfig;
    private final MessageService messages;
    private final Storage storage;

    private final Map<UUID, Storage.DailyState> states = new HashMap<>();
    private final Set<String> notified = new HashSet<>();
    private final BukkitTask tickTask;

    private MenuService menus;
    private Supplier<KeyGrantGateway> gateway = () -> null;

    public DailyService(JavaPlugin plugin, ConfigManager config, DailyConfig dailyConfig,
                        MessageService messages, Storage storage) {
        this.plugin = plugin;
        this.config = config;
        this.dailyConfig = dailyConfig;
        this.messages = messages;
        this.storage = storage;
        // Раз в секунду прибавляем время онлайна и обновляем готовые меню.
        this.tickTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 100L, 20L);
    }

    public void setMenus(MenuService menus) {
        this.menus = menus;
    }

    public void setGateway(Supplier<KeyGrantGateway> gateway) {
        this.gateway = gateway;
    }

    public DailyConfig config() {
        return dailyConfig;
    }

    public boolean premium(Player player) {
        return player.hasPermission(PREMIUM_PERMISSION);
    }

    /** Актуальное состояние игрока на текущие сутки (в часовом поясе конфига). */
    public Storage.DailyState state(UUID uuid) {
        String today = today();
        Storage.DailyState state = states.get(uuid);
        if (state == null) {
            state = storage.loadDaily(uuid);
            if (state == null) state = new Storage.DailyState(uuid, today, 0, 0, "");
            states.put(uuid, state);
        }
        if (!state.day().equals(today)) {
            state = new Storage.DailyState(uuid, today, 0, state.claimed(), state.lastClaimedDay());
            states.put(uuid, state);
            persist(state);
        }
        return state;
    }

    public int minutesLeft(Player player) {
        Storage.DailyState state = state(player.getUniqueId());
        int missing = dailyConfig.requiredSeconds() - state.seconds();
        return missing <= 0 ? 0 : (missing + 59) / 60;
    }

    public boolean canClaim(Player player) {
        if (!player.hasPermission(PERMISSION)) return false;
        Storage.DailyState state = state(player.getUniqueId());
        return state.seconds() >= dailyConfig.requiredSeconds()
                && !state.day().equals(state.lastClaimedDay())
                && state.claimed() < dailyConfig.days().size();
    }

    public void onJoin(Player player) {
        if (canClaim(player)) remind(player);
    }

    public void onQuit(Player player) {
        Storage.DailyState state = states.get(player.getUniqueId());
        if (state != null) persist(state);
    }

    /** Левый клик по готовой вагонетке в меню. */
    public void claim(Player player) {
        if (!player.hasPermission(PERMISSION)) {
            messages.send(player, "no-permission");
            return;
        }
        Storage.DailyState state = state(player.getUniqueId());
        DailyConfig.Day day = dailyConfig.day(state.claimed());
        if (day == null) {
            messages.send(player, "daily-all-claimed");
            messages.sound(player, "fail", Sound.BLOCK_NOTE_BLOCK_BASS);
            return;
        }
        if (state.day().equals(state.lastClaimedDay())) {
            messages.send(player, "daily-already-claimed", "day", state.claimed());
            messages.sound(player, "fail", Sound.BLOCK_NOTE_BLOCK_BASS);
            return;
        }
        if (state.seconds() < dailyConfig.requiredSeconds()) {
            messages.send(player, "daily-not-ready",
                    "minutes", minutesLeft(player), "required", dailyConfig.requiredMinutes());
            messages.sound(player, "fail", Sound.BLOCK_NOTE_BLOCK_BASS);
            return;
        }

        boolean premium = premium(player);
        grant(player, day.normal(), false);
        if (premium) grant(player, day.premium(), true);

        Storage.DailyState updated = new Storage.DailyState(player.getUniqueId(), state.day(),
                state.seconds(), state.claimed() + 1, state.day());
        states.put(player.getUniqueId(), updated);
        persist(updated);

        String premiumText = premium
                ? " <gray>+</gray> " + PREMIUM_LABEL + " <white>" + day.premium().label() + "</white>"
                : "";
        messages.send(player, "daily-claimed",
                "day", day.number(),
                "icon_name", day.iconName(),
                "reward", day.normal().label(),
                "premium", premiumText);
        messages.sound(player, "success", Sound.ENTITY_PLAYER_LEVELUP);
        if (menus != null) menus.refreshIfOpen(player);
    }

    private void grant(Player player, DailyConfig.Reward reward, boolean premium) {
        switch (reward.kind()) {
            case ITEM -> giveItem(player, reward, premium);
            case CASE -> giveCase(player, reward.caseId());
            case MONEY, POINTS, TITLE -> command(player, reward, premium);
        }
    }

    private void giveItem(Player player, DailyConfig.Reward reward, boolean premium) {
        ItemStack stack = ItemUtil.stack(reward.material(), reward.amount());
        String color = premium ? "#D8E4E6" : ACCENT;
        ItemUtil.decorate(stack, "<!italic><" + color + "><bold>" + reward.label() + "</bold></" + color + ">",
                List.of("<!italic><#94A3B8>Ежедневная награда</#94A3B8>"));

        for (DailyConfig.Enchant spec : reward.enchantments()) {
            Enchantment enchantment = DailyConfig.enchantment(spec);
            if (enchantment != null) stack.addEnchantment(enchantment, spec.level());
        }

        Map<Integer, ItemStack> left = player.getInventory().addItem(stack);
        for (ItemStack extra : left.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), extra);
        }
    }

    private void command(Player player, DailyConfig.Reward reward, boolean premium) {
        if (reward.command().isBlank()) {
            if (reward.kind() == DailyConfig.Kind.TITLE) {
                messages.send(player, "daily-title-stub");
            } else {
                messages.send(player, "daily-command-unavailable", "kind", reward.kind().name());
                plugin.getLogger().warning("Daily reward command is empty: " + reward.kind());
            }
            return;
        }
        String command = reward.command()
                .replace("{player}", player.getName())
                .replace("{name}", player.getName())
                .replace("{uuid}", player.getUniqueId().toString());
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    private void giveCase(Player player, String caseId) {
        if (caseId == null || caseId.isBlank()) {
            messages.send(player, "daily-case-unavailable", "case", "—");
            return;
        }
        KeyGrantGateway gateway = this.gateway.get();
        if (gateway == null || !gateway.available()) {
            messages.send(player, "daily-case-unavailable", "case", caseId);
            return;
        }
        UUID uuid = player.getUniqueId();
        gateway.giveKey(uuid, caseId, plugin.getName(), uuid).whenComplete((result, ex) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (ex == null && result != null && result.success()) return;
                    Player online = Bukkit.getPlayer(uuid);
                    if (online != null) messages.send(online, "daily-case-failed", "case", caseId);
                    plugin.getLogger().warning("Daily case grant failed (" + caseId + "): "
                            + (ex != null ? ex.getMessage() : result == null ? "null" : result.failure()));
                }));
    }

    private void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.hasPermission(PERMISSION)) continue;
            UUID uuid = player.getUniqueId();
            Storage.DailyState state = state(uuid);
            if (state.seconds() < dailyConfig.requiredSeconds()) {
                Storage.DailyState updated = new Storage.DailyState(uuid, state.day(),
                        state.seconds() + 1, state.claimed(), state.lastClaimedDay());
                states.put(uuid, updated);
                if (updated.seconds() % 30 == 0 || updated.seconds() == dailyConfig.requiredSeconds()) {
                    persist(updated);
                }
            }
            if (canClaim(player)) remind(player);
            if (menus != null) menus.refreshDailyIfOpen(player);
        }
    }

    private void remind(Player player) {
        String key = player.getUniqueId() + "|" + today();
        if (!notified.add(key)) return;
        messages.send(player, "daily-reminder");
        messages.sound(player, "click", Sound.UI_BUTTON_CLICK);
    }

    private void persist(Storage.DailyState state) {
        try {
            storage.saveDaily(state);
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Не удалось сохранить /daily прогресс " + state.uuid() + ": " + ex.getMessage());
        }
    }

    private String today() {
        return LocalDate.now(config.zone()).toString();
    }

    public void shutdown() {
        if (tickTask != null && !tickTask.isCancelled()) tickTask.cancel();
        for (Storage.DailyState state : states.values()) persist(state);
        states.clear();
        notified.clear();
    }
}
