package ru.cloudwars.cloudrewards.config;

import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Настройки ежедневных наград: 7 дней, обычная и premium-ветки. */
public final class DailyConfig {

    public enum Kind {
        ITEM,
        CASE,
        MONEY,
        POINTS,
        TITLE
    }

    public record Enchant(String key, int level) {
    }

    public record Reward(Kind kind, String material, int amount, String caseId, String command,
                         String label, List<Enchant> enchantments) {
    }

    /** Название иконки награды + номер дня. */
    public record Day(int number, String iconName, Reward normal, Reward premium) {
    }

    private final ConfigManager config;
    private final JavaPlugin plugin;

    private List<Day> days = List.of();
    private int requiredSeconds = 3600;
    private Map<String, String> cases = Map.of();
    private Map<String, String> commands = Map.of();

    public DailyConfig(ConfigManager config, JavaPlugin plugin) {
        this.config = config;
        this.plugin = plugin;
    }

    public void load() {
        ConfigurationSection root = config.section("daily");
        if (root == null) root = config.config().createSection("daily");

        requiredSeconds = Math.max(1, root.getInt("required-minutes", 60)) * 60;

        cases = stringMap(root.getConfigurationSection("cases"));
        if (cases.isEmpty()) {
            cases = Map.of(
                    "currency", "CURRENCY",
                    "ruby", "RUBY",
                    "treasure-small", "TREASURE_SMALL",
                    "treasure-medium", "TREASURE_MEDIUM");
        }

        commands = stringMap(root.getConfigurationSection("commands"));
        if (commands.isEmpty()) {
            commands = Map.of(
                    "coins", "eco give {player} 5000",
                    "rubies", "points give {player} 10",
                    "title", "");
        }

        List<Day> parsed = new ArrayList<>();
        ConfigurationSection rewards = root.getConfigurationSection("rewards");
        if (rewards != null) {
            for (String key : rewards.getKeys(false)) {
                int number = parseNumber(key, rewards.getConfigurationSection(key));
                if (number < 1 || number > 7) continue;
                ConfigurationSection day = rewards.getConfigurationSection(key);
                if (day == null) continue;
                Reward normal = reward(day.getConfigurationSection("normal"), "ITEM", "STONE", 1);
                Reward premium = reward(day.getConfigurationSection("premium"), "ITEM", "STONE", 1);
                if (normal == null || premium == null) continue;
                String iconName = day.getString("icon-name", defaultIconName(number));
                parsed.add(new Day(number, iconName.isBlank() ? defaultIconName(number) : iconName, normal, premium));
            }
        }
        if (parsed.isEmpty()) parsed.addAll(defaults());

        parsed.sort(Comparator.comparingInt(Day::number));
        days = List.copyOf(parsed);
        plugin.getLogger().fine("DailyConfig: загружено дней — " + days.size());
    }

    private static int parseNumber(String key, ConfigurationSection section) {
        try {
            return Integer.parseInt(key);
        } catch (NumberFormatException ignored) {
            return section == null ? -1 : section.getInt("day", -1);
        }
    }

    private Reward reward(ConfigurationSection section, String defaultKind,
                          String defaultMaterial, int defaultAmount) {
        if (section == null) {
            return new Reward(Kind.ITEM, defaultMaterial, defaultAmount, "", "", "Награда", List.of());
        }
        Kind kind = kind(section.getString("kind", defaultKind));
        int amount = Math.max(1, section.getInt("amount", defaultAmount));
        String caseId = resolveCase(section.getString("case", ""));
        String command = resolveCommand(section.getString("command", ""));
        String label = section.getString("label", "");
        if (label.isBlank()) label = fallbackLabel(kind, caseId, command, amount);
        return new Reward(kind,
                section.getString("material", defaultMaterial),
                amount,
                caseId,
                command,
                label,
                enchants(section));
    }

    private static Kind kind(String raw) {
        if (raw == null) return Kind.ITEM;
        try {
            return Kind.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return Kind.ITEM;
        }
    }

    private String resolveCase(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String alias = raw.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        String configured = cases.get(alias);
        return configured == null || configured.isBlank() ? raw.trim() : configured;
    }

    private String resolveCommand(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String alias = raw.trim().toLowerCase(Locale.ROOT);
        return commands.getOrDefault(alias, raw.trim());
    }

    private static String fallbackLabel(Kind kind, String caseId, String command, int amount) {
        return switch (kind) {
            case ITEM -> amount + " предметов";
            case CASE -> caseId;
            case MONEY, POINTS, TITLE -> command.isBlank() ? "Награда" : command;
        };
    }

    /** Поддерживаем и список строк "efficiency:5", и секцию с ключами. */
    private static List<Enchant> enchants(ConfigurationSection reward) {
        List<Enchant> result = new ArrayList<>();
        ConfigurationSection section = reward.getConfigurationSection("enchantments");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                String id = key.contains(":") ? key : normalizeEnchant(key);
                result.add(new Enchant(id, Math.max(1, section.getInt(key, 1))));
            }
        } else {
            for (String entry : reward.getStringList("enchantments")) {
                String[] parts = entry.split(":", 2);
                String id = normalizeEnchant(parts[0].trim());
                int level = parts.length > 1 ? parseInt(parts[1], 1) : 1;
                result.add(new Enchant(id, Math.max(1, level)));
            }
        }
        return List.copyOf(result);
    }

    private static String normalizeEnchant(String raw) {
        String value = raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        if (value.startsWith("minecraft:")) return value.substring("minecraft:".length());
        return switch (value) {
            case "sharpness" -> "sharpness";
            case "efficiency", "dig_speed" -> "efficiency";
            case "fortune", "loot_bonus_blocks" -> "fortune";
            case "mending" -> "mending";
            case "unbreaking" -> "unbreaking";
            default -> value;
        };
    }

    private static int parseInt(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static Map<String, String> stringMap(ConfigurationSection section) {
        if (section == null) return Map.of();
        Map<String, String> result = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            String value = section.getString(key, "");
            if (value != null) {
                result.put(key.toLowerCase(Locale.ROOT).replace('_', '-'), value);
            }
        }
        return result;
    }

    /** Минимальный набор наград, если секция daily отсутствует в конфиге. */
    private static List<Day> defaults() {
        return List.of(
                new Day(1, defaultIconName(1), item("COOKED_BEEF", 16, "16 стейков"),
                        item("GOLDEN_CARROT", 16, "16 золотой моркови")),
                new Day(2, defaultIconName(2), item("DIAMOND", 16, "16 алмазов"),
                        item("NETHERITE_INGOT", 2, "2 незеритовых слитка")),
                new Day(3, defaultIconName(3), plain(Kind.MONEY, "eco give {player} 5000", "<#FC6F00>5000⛃"),
                        plain(Kind.CASE, "CURRENCY", "Валютный кейс")),
                new Day(4, defaultIconName(4), item("GOLDEN_APPLE", 12, "12 золотых яблок"),
                        item("ENCHANTED_GOLDEN_APPLE", 1, "Зачарованное золотое яблоко")),
                new Day(5, defaultIconName(5), plain(Kind.TITLE, "", "Титул (скоро)"),
                        enchantedPickaxe()),
                new Day(6, defaultIconName(6), plain(Kind.CASE, "TREASURE_SMALL", "Малый сундук сокровищницы"),
                        plain(Kind.CASE, "TREASURE_MEDIUM", "Средний сундук сокровищницы")),
                new Day(7, defaultIconName(7), plain(Kind.POINTS, "points give {player} 10", "<#EE1D70>10₪"),
                        plain(Kind.CASE, "RUBY", "Рубиновый кейс")));
    }

    private static String defaultIconName(int day) {
        return switch (day) {
            case 1 -> "День I";
            case 2 -> "День II";
            case 3 -> "День III";
            case 4 -> "День IV";
            case 5 -> "День V";
            case 6 -> "День VI";
            case 7 -> "День VII";
            default -> "День " + day;
        };
    }

    private static Reward item(String material, int amount, String label) {
        return new Reward(Kind.ITEM, material, amount, "", "", label, List.of());
    }

    private static Reward plain(Kind kind, String value, String label) {
        return new Reward(kind, "STONE", 1,
                kind == Kind.CASE ? value : "",
                kind == Kind.CASE ? "" : value,
                label, List.of());
    }

    private static Reward enchantedPickaxe() {
        return new Reward(Kind.ITEM, "NETHERITE_PICKAXE", 1, "", "",
                "Кирка: Эффективность 5, Удача 3, Починка",
                List.of(new Enchant("efficiency", 5), new Enchant("fortune", 3), new Enchant("mending", 1)));
    }

    /** Преобразование spell-id из конфига в Bukkit-чары. */
    public static Enchantment enchantment(Enchant spec) {
        return Enchantment.getByKey(NamespacedKey.minecraft(spec.key()));
    }

    public List<Day> days() {
        return days;
    }

    public Day day(int index) {
        return index >= 0 && index < days.size() ? days.get(index) : null;
    }

    public int requiredSeconds() {
        return requiredSeconds;
    }

    public int requiredMinutes() {
        return Math.max(1, requiredSeconds / 60);
    }

}
