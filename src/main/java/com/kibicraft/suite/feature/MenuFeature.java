package com.kibicraft.suite.feature;

import com.kibicraft.suite.GeyserBridge;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.geysermc.cumulus.form.SimpleForm;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * /gmenu 基岩表单菜单（迁移自旧 GMENU + TrMenu，配置在 menus.yml）。
 * 原生 Brigadier 命令 + 直接调 GeyserApi.sendForm —— 修复旧版 /gmenu 不弹窗。
 */
public final class MenuFeature {
    private final KibiSuite plugin;
    private final Settings settings;

    /** 一个分类：标题 + 内容 + 按钮列表（label, command） */
    private static final class Cat {
        String key, title, content;
        final List<String[]> items = new ArrayList<>(); // {label, command}
    }

    private final List<Cat> categories = new ArrayList<>();

    public MenuFeature(KibiSuite plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        load();
    }

    public void reload() { categories.clear(); load(); }
    public void stop() { }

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
                    cat.items.add(new String[]{label, command});
                }
            }
            categories.add(cat);
        }
    }

    public void open(Player player) {
        plugin.getLogger().info("[菜单] open 被触发: " + player.getName() + " (" + player.getUniqueId() + ")");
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

        SimpleForm.Builder b = SimpleForm.builder().title(title).content(content);
        for (Cat cat : categories) b.button(settings.theme(cat.title));
        b.button(back);
        b.validResultHandler(response -> {
            int i = response.clickedButtonId();
            if (i >= 0 && i < categories.size()) showCategory(uuid, categories.get(i), back);
        }).closedOrInvalidResultHandler(() -> { });
        GeyserBridge.sendForm(uuid, b.build());
    }

    private void showCategory(UUID uuid, Cat cat, String back) {
        SimpleForm.Builder b = SimpleForm.builder()
                .title(settings.theme(cat.title))
                .content(settings.theme(cat.content));
        for (String[] item : cat.items) b.button(settings.theme(item[0]));
        b.button(back);
        b.validResultHandler(response -> {
            int i = response.clickedButtonId();
            if (i < 0) return;
            if (i == cat.items.size()) { showMain(uuid); return; } // 返回
            if (i < cat.items.size()) {
                String cmd = cat.items.get(i)[1];
                if (cmd != null && !cmd.isEmpty()) {
                    Player p = plugin.getServer().getPlayer(uuid);
                    if (p != null) {
                        final String finalCmd = cmd;
                        plugin.getServer().getScheduler().runTask(plugin, () -> p.performCommand(finalCmd));
                    }
                }
            }
        }).closedOrInvalidResultHandler(() -> { });
        GeyserBridge.sendForm(uuid, b.build());
    }
}
