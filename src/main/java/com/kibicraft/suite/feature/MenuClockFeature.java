package com.kibicraft.suite.feature;

import com.kibicraft.suite.CumulusForms;
import com.kibicraft.suite.GeyserBridge;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.TrMenuOpener;
import com.kibicraft.suite.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * 接管 GiveClock 的「菜单时钟」物品：进服补发、右键打开、基岩端菜单类型偏好。
 *
 * <p>存量兼容：只按物品材质 + 显示名 / lore 识别，不依赖 GiveClock 的类或 NBT，
 * 因此删除 GiveClock 后老玩家手上的时钟仍然可用。</p>
 */
public final class MenuClockFeature implements Listener {
    private final KibiSuite plugin;
    private final Settings settings;
    private File store;
    private YamlConfiguration prefs;
    private boolean registered = false;

    public MenuClockFeature(KibiSuite plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        loadPrefs();
    }

    public void start() {
        stop();
        if (!settings.clockEnabled()) return;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        registered = true;
        KibiSuite.debug("[菜单时钟] 已启用，材质=" + settings.clockMaterial() + " 默认类型=" + settings.clockDefaultType());
    }

    public void stop() {
        if (registered) {
            HandlerList.unregisterAll(this);
            registered = false;
        }
    }

    public void reload() { loadPrefs(); start(); }

    private void loadPrefs() {
        try {
            store = new File(plugin.getDataFolder(), "menu-preferences.yml");
            prefs = YamlConfiguration.loadConfiguration(store);
        } catch (Throwable t) {
            KibiSuite.warn("[菜单时钟] 读取偏好失败: " + t);
            prefs = new YamlConfiguration();
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!settings.clockGiveOnJoin()) return;
        // GiveClock 还在时由它发钟，避免玩家背包里出现两个菜单物品。
        if (Bukkit.getPluginManager().getPlugin("GiveClock") != null) return;
        Player p = event.getPlayer();
        if (hasClock(p)) return;
        ItemStack clock = createClock();
        if (p.getInventory().firstEmpty() == -1) {
            p.sendMessage(settings.theme(settings.clockFullMessage()));
            return;
        }
        p.getInventory().addItem(clock);
        p.sendMessage(settings.theme(settings.clockJoinMessage()));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        if (!settings.clockEnabled()) return;
        org.bukkit.event.block.Action action = event.getAction();
        if (action != org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                && action != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (item == null || !isMenuClock(item)) return;

        // 事件由本插件全权接管：不恢复 TrMenu 的 material:clock 绑定，
        // 避免基岩玩家右键时被 TrMenu 与本插件双开菜单。
        event.setCancelled(true);

        Player p = event.getPlayer();
        UUID uuid = p.getUniqueId();
        // ★ 必须按玩家类型分流：Java 玩家无法渲染基岩表单，直接打开 TrMenu 主菜单。
        // 2.1.2 曾误删此判断，导致 Java 玩家右键走 showChoice() 弹基岩表单而无任何反应。
        if (!GeyserBridge.isBedrock(uuid)) {
            openJava(p);
            return;
        }
        String pref = getPref(uuid);
        if (pref == null || pref.equals("ask")) pref = settings.clockDefaultType();
        if (pref.equals("java")) { openJava(p); return; }
        if (pref.equals("bedrock")) { openBedrock(p); return; }
        showChoice(p);
    }

    private ItemStack createClock() {
        Material mat = Material.matchMaterial(settings.clockMaterial());
        if (mat == null) mat = Material.CLOCK;
        ItemStack item = new ItemStack(mat, 1);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(settings.clockName());
            if (!settings.clockLore().isEmpty()) meta.setLore(settings.clockLore());
            item.setItemMeta(meta);
        }
        return item;
    }

    /** 兼容 GiveClock 旧物品：CLOCK + 名字「菜单」或 lore 含「右键打开菜单」。 */
    private boolean isMenuClock(ItemStack item) {
        Material expected = Material.matchMaterial(settings.clockMaterial());
        if (expected == null || item.getType() != expected) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        String display = meta.hasDisplayName() ? ChatColor.stripColor(meta.getDisplayName()) : "";
        String expectedName = ChatColor.stripColor(settings.clockName());
        if (!expectedName.isEmpty() && display.equals(expectedName)) return true;
        List<String> lore = meta.hasLore() ? meta.getLore() : List.of();
        for (String line : lore) {
            String plain = ChatColor.stripColor(line);
            if (plain.contains("右键打开菜单")) return true;
            for (String cfg : settings.clockLore()) {
                if (!plain.isEmpty() && plain.contains(ChatColor.stripColor(cfg))) return true;
            }
        }
        return false;
    }

    private boolean hasClock(Player p) {
        for (ItemStack item : p.getInventory().getContents()) {
            if (item != null && isMenuClock(item)) return true;
        }
        return false;
    }

    private void openJava(Player p) {
        KibiSuite.debug("[菜单时钟] " + p.getName() + " 打开 Java 菜单");
        // cd 是 TrMenu 绑定命令，performCommand 不会触发其 preprocess 监听。
        // 优先反射调用 TrMenu API 直接打开；失败则用 chat("/cd") 模拟真实发言，
        // 这样会触发 PlayerCommandPreprocessEvent，TrMenu 的绑定命令监听即可生效。
        if (!TrMenuOpener.open(p, settings.clockTrMenuId())) {
            p.chat("/" + settings.clockJavaCommand());
        }
    }

    private void openBedrock(Player p) {
        KibiSuite.debug("[菜单时钟] " + p.getName() + " 打开基岩原生菜单");
        p.performCommand(settings.menuCommand());
    }

    private void showChoice(Player p) {
        Object form = CumulusForms.simple(
                settings.theme(settings.clockTitle()),
                settings.theme(settings.clockContent()),
                Arrays.asList(settings.theme(settings.clockButtonJava()),
                        settings.theme(settings.clockButtonBedrock()),
                        settings.theme(settings.clockButtonDefault())),
                choiceIcons(),
                id -> {
                    if (id == 0) openJava(p);
                    else if (id == 1) openBedrock(p);
                    else if (id == 2) showDefault(p);
                });
        GeyserBridge.sendForm(p.getUniqueId(), form);
    }

    /** 供指令调用：直接打开「设置默认菜单类型」表单。 */
    public void openDefaultForm(Player p) {
        if (!settings.clockEnabled()) {
            p.sendMessage("§c菜单时钟功能已在配置中关闭。");
            return;
        }
        if (!GeyserBridge.isBedrock(p.getUniqueId())) {
            p.sendMessage("§e该设置仅适用于基岩版玩家。");
            return;
        }
        showDefault(p);
    }

    private void showDefault(Player p) {
        Object form = CumulusForms.simple(
                settings.theme(settings.clockDefaultTitle()),
                settings.theme(settings.clockDefaultContent()),
                Arrays.asList(settings.theme(settings.clockButtonJava()),
                        settings.theme(settings.clockButtonBedrock()),
                        settings.theme(settings.clockButtonAsk())),
                choiceIcons(),
                id -> {
                    String type = id == 0 ? "java" : (id == 1 ? "bedrock" : "ask");
                    if (settings.clockRememberChoice()) savePref(p.getUniqueId(), type);
                    // 聊天提示默认关闭：深色聊天背景下浅色 token 对比度不足，且玩家反馈反复出现。
                    // 需要时用 chat-notice: true 开启，配色走 contrast-mode 压暗。
                    if (settings.clockChatNotice()) {
                        String label = type.equals("java") ? "Java 版菜单"
                                : (type.equals("bedrock") ? "基岩原生菜单" : "每次询问");
                        p.sendMessage(settings.theme(settings.clockChoiceMessage()).replace("{type}", label));
                    }
                    if (type.equals("java")) openJava(p);
                    else if (type.equals("bedrock")) openBedrock(p);
                    else showChoice(p);
                });
        GeyserBridge.sendForm(p.getUniqueId(), form);
    }

    /** 菜单类型选择窗的三个按钮图标；未开启图标或留空时返回空串（无图标）。 */
    private java.util.List<String> choiceIcons() {
        if (!settings.formIconsEnabled()) return Arrays.asList("", "", "");
        String type = settings.formIconType();
        String prefix = type.equals("URL") ? "URL:" : "PATH:";
        String a = settings.raw("menu-clock.form.icon-java", "");
        String b = settings.raw("menu-clock.form.icon-bedrock", "");
        String c = settings.raw("menu-clock.form.icon-default", "");
        java.util.function.Function<String, String> norm = v -> {
            if (v == null || v.isBlank() || v.equalsIgnoreCase("none")) return "";
            return v.contains(":") ? v : prefix + v;
        };
        return Arrays.asList(norm.apply(a), norm.apply(b), norm.apply(c));
    }

    private String getPref(UUID uuid) {
        if (!settings.clockRememberChoice() || prefs == null) return null;
        String v = prefs.getString("choices." + uuid, null);
        return (v == null || v.isBlank()) ? null : v.toLowerCase();
    }

    private void savePref(UUID uuid, String type) {
        if (prefs == null) return;
        try {
            prefs.set("choices." + uuid, type);
            if (store != null) prefs.save(store);
        } catch (Throwable t) {
            KibiSuite.warn("[菜单时钟] 保存偏好失败: " + t);
        }
    }
}
