package com.kibicraft.suite.feature;

import com.kibicraft.suite.CumulusForms;
import com.kibicraft.suite.GeyserBridge;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * /gmenu 基岩表单菜单（迁移自旧 GMENU + TrMenu，配置在 menus.yml）。
 * 按钮图标与高对比配色由 config.yml 的 menu-form / theme.contrast-mode 控制。
 */
public final class MenuFeature {
    private final KibiSuite plugin;
    private final Settings settings;
    private final TeleportForms teleportForms;

    /** 一个分类：标题 + 内容 + 按钮列表（label, command, icon, action） */
    private static final class Cat {
        String key, title, content, icon;
        final List<String[]> items = new ArrayList<>();
    }

    private final List<Cat> categories = new ArrayList<>();

    public MenuFeature(KibiSuite plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.teleportForms = new TeleportForms(settings);
        load();
    }

    public void reload() { categories.clear(); load(); }
    public void stop() { }

    /**
     * 给按钮文字追加换行以加大行高——基岩 SimpleForm 没有独立的间距 API，
     * 图标与文字挤在一起时，用 \n 撑高按钮是最稳定的做法。数量由 config.yml 的
     * menu-form.button-spacing 控制（0=不加）。
     */
    private String pad(String label) {
        int n = settings.buttonSpacing();
        if (n <= 0) return label;
        StringBuilder sb = new StringBuilder(label);
        for (int i = 0; i < n; i++) sb.append('\n');
        return sb.toString();
    }

    private void load() {
        FileConfiguration m = settings.menus();
        if (m == null) return;
        ConfigurationSection cats = m.getConfigurationSection("categories");
        if (cats == null) return;
        for (String key : cats.getKeys(false)) {
            ConfigurationSection sec = cats.getConfigurationSection(key);
            if (sec == null || !sec.getBoolean("enabled", true)) continue;
            Cat cat = new Cat();
            cat.key = key;
            cat.title = sec.getString("title", key);
            cat.content = sec.getString("content", "");
            cat.icon = iconValue(sec.getString("icon", ""), key);
            List<?> raw = sec.getList("items");
            if (raw != null) {
                for (Object o : raw) {
                    if (!(o instanceof java.util.Map<?, ?> rawMap)) continue;
                    @SuppressWarnings("unchecked")
                    java.util.Map<String, Object> map = (java.util.Map<String, Object>) rawMap;
                    Object en = map.get("enabled");
                    if (en != null && !Boolean.parseBoolean(String.valueOf(en))) continue;
                    String label = String.valueOf(map.getOrDefault("label", "按钮"));
                    String command = String.valueOf(map.getOrDefault("command", ""));
                    String icon = iconValue(String.valueOf(map.getOrDefault("icon", "")), "");
                    String action = String.valueOf(map.getOrDefault("action", ""));
                    cat.items.add(new String[]{label, command, icon, action});
                }
            }
            categories.add(cat);
        }
    }

    /** 没写图标时按分类 key 用默认图标；仍为空则不显示图标。 */
    private String iconValue(String raw, String categoryKey) {
        if (raw != null && !raw.isBlank() && !raw.equalsIgnoreCase("none")) {
            String v = raw;
            if (!v.contains(":")) v = settings.formIconType() + ":" + v;
            return v;
        }
        if (categoryKey == null || categoryKey.isEmpty()) return "";
        String def = settings.defaultCategoryIcon(categoryKey);
        if (def == null || def.isBlank()) return "";
        return def.contains(":") ? def : settings.formIconType() + ":" + def;
    }

    public void open(Player player) {
        KibiSuite.debug("[菜单] open 被触发: " + player.getName() + " (" + player.getUniqueId() + ")");
        if (!settings.menuEnabled()) {
            player.sendMessage("§c菜单功能已在配置中关闭。");
            return;
        }
        showMain(player.getUniqueId());
    }

    private void showMain(UUID uuid) {
        FileConfiguration m = settings.menus();
        String title = settings.theme(m.getString("main.title", "{title}心域物语 · 菜单"));
        String content = settings.theme(m.getString("main.content", "{text}选择一个分类："));
        String back = settings.theme(m.getString("main.back-button", "{back}返回上一级"));
        String backIcon = iconValue(m.getString("main.back-icon", ""), "back");

        List<String> buttons = new ArrayList<>();
        List<String> icons = new ArrayList<>();
        for (Cat cat : categories) {
            buttons.add(pad(settings.theme(cat.title)));
            icons.add(settings.formIconsEnabled() ? cat.icon : "");
        }
        buttons.add(pad(back));
        icons.add(settings.formIconsEnabled() ? backIcon : "");
        Object form = CumulusForms.simple(title, content, buttons, icons, i -> {
            if (i >= 0 && i < categories.size()) showCategory(uuid, categories.get(i), back);
        });
        GeyserBridge.sendForm(uuid, form);
    }

    private void showCategory(UUID uuid, Cat cat, String back) {
        List<String> buttons = new ArrayList<>();
        List<String> icons = new ArrayList<>();
        for (String[] item : cat.items) {
            buttons.add(pad(settings.theme(item[0])));
            icons.add(settings.formIconsEnabled() ? item[2] : "");
        }
        buttons.add(pad(back));
        icons.add(settings.formIconsEnabled() ? iconValue("", "back") : "");
        Object form = CumulusForms.simple(settings.theme(cat.title), settings.theme(cat.content), buttons, icons, i -> {
            if (i < 0) return;
            if (i == cat.items.size()) { showMain(uuid); return; } // 返回
            if (i < cat.items.size()) {
                String[] item = cat.items.get(i);
                String cmd = item[1];
                String action = item.length > 3 ? item[3] : "";
                Player p = plugin.getServer().getPlayer(uuid);
                if (p == null) return;
                // action 优先：打开对应的 CustomForm，而不是直接执行命令
                if (action != null && !action.isBlank()) {
                    // 返回上一级：回到当前分类菜单（表单底部「返回上一级」按钮 / CustomForm 的返回项用它）
                    final Runnable backToCategory = () -> showCategory(uuid, cat, back);
                    switch (action.toLowerCase()) {
                        case "tpa-input", "tpa-list" -> teleportForms.openTpa(p, backToCategory);
                        case "dominion-all" -> teleportForms.openDominionAll(p, backToCategory);
                        case "dominion-mine" -> teleportForms.openDominionMine(p, backToCategory);
                        default -> {
                            if (cmd != null && !cmd.isEmpty()) {
                                final String finalCmd = cmd;
                                plugin.getServer().getScheduler().runTask(plugin, () -> p.performCommand(finalCmd));
                            }
                        }
                    }
                    return;
                }
                if (cmd != null && !cmd.isEmpty()) {
                    final String finalCmd = cmd;
                    plugin.getServer().getScheduler().runTask(plugin, () -> p.performCommand(finalCmd));
                }
            }
        });
        GeyserBridge.sendForm(uuid, form);
    }
}
