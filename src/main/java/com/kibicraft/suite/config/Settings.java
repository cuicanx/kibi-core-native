package com.kibicraft.suite.config;

import com.kibicraft.suite.KibiSuite;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 集中读取 config.yml / menus.yml，并提供主题配色占位符替换。 */
public final class Settings {
    private final KibiSuite plugin;
    private FileConfiguration cfg;
    private FileConfiguration menus;
    private final Map<String, String> tokens = new LinkedHashMap<>();

    public Settings(KibiSuite plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        plugin.reloadConfig();
        cfg = plugin.getConfig();
        File menuFile = new File(plugin.getDataFolder(), "menus.yml");
        if (!menuFile.exists()) plugin.saveResource("menus.yml", false);
        menus = YamlConfiguration.loadConfiguration(menuFile);
        rebuildTokens();
    }

    private void rebuildTokens() {
        tokens.clear();
        // 基岩表单默认白底：高对比模式把浅色系压暗，避免灰/蓝文字看不清。
        boolean contrast = cfg.getBoolean("theme.contrast-mode", true);
        tokens.put("title", darken(c("theme.title", "§9§l"), contrast));
        tokens.put("accent", darken(c("theme.accent", "§b"), contrast));
        tokens.put("text", darken(c("theme.text", "§7"), contrast));
        tokens.put("highlight", darken(c("theme.highlight", "§f"), contrast));
        tokens.put("primary", darken(c("theme.primary", "§a§l"), contrast));
        tokens.put("secondary", darken(c("theme.secondary", "§8§l"), contrast));
        tokens.put("back", darken(c("theme.back", "§c§l"), contrast));
        tokens.put("server", c("basic.server-name", "心域物语"));
        tokens.put("qq", c("basic.qq-group", "683070626"));
        tokens.put("url", c("basic.website", "https://kibi.42web.io/"));
    }

    /** 把 {title}/{accent}/{server}... 占位符替换为当前配色与常量。 */
    public String theme(String s) {
        if (s == null) return "";
        String out = s;
        for (Map.Entry<String, String> e : tokens.entrySet()) {
            out = out.replace("{" + e.getKey() + "}", e.getValue());
        }
        return out.replace("&", "§").replace("\\n", "\n");
    }

    /** 把白底上偏浅的颜色压暗：§b→§1、§7→§8、§f→§0、§a→§2。 */
    private static String darken(String s, boolean enabled) {
        if (!enabled || s == null) return s;
        return s.replace("§b", "§1").replace("§7", "§8")
                .replace("§f", "§0").replace("§a", "§2");
    }

    private String c(String path, String def) {
        String v = cfg.getString(path, def);
        return v == null ? def : v;
    }

    /** 读取原始配置值（不做主题占位符替换）。 */
    public String raw(String path, String def) { return c(path, def); }

    // ---------- 总开关 ----------
    public boolean welcomeEnabled() { return cfg.getBoolean("features.welcome-form", true); }
    public boolean registerEnabled() { return cfg.getBoolean("features.register-form", true); }
    public boolean tpaEnabled() { return cfg.getBoolean("features.tpa-form", true); }
    public boolean menuEnabled() { return cfg.getBoolean("features.menu", true); }
    public boolean fakePlayersEnabled() { return cfg.getBoolean("features.fake-players", true) && cfg.getBoolean("fake-players.enabled", true); }
    public boolean statsEnabled() { return cfg.getBoolean("features.stats", true); }
    public boolean diagnosticsEnabled() { return cfg.getBoolean("features.diagnostics", true); }

    /** 调试模式：可用 /kibi-core debug 切换，也可在 config.yml 打开后热重载插件生效。 */
    public boolean debugEnabled() { return cfg.getBoolean("debug.enabled", false); }
    public void setDebugEnabled(boolean on) {
        cfg.set("debug.enabled", on);
        plugin.saveConfig();
    }

    // ---------- 命令 ----------
    public String menuCommand() { return c("commands.menu", "gmenu"); }
    public String adminCommand() { return c("commands.admin", "kibi-core"); }

    // ---------- 欢迎 ----------
    public boolean welcomeBedrockOnly() { return cfg.getBoolean("welcome.bedrock-only", true); }
    public List<String> welcomeContent() { return cfg.getStringList("welcome.content"); }
    public String welcomeJoin() { return c("welcome.button-join", "加入玩家群"); }
    public String welcomeWeb() { return c("welcome.button-web", "访问官网"); }
    public String welcomeOk() { return c("welcome.button-ok", "知道了"); }

    // ---------- 注册（基岩无感自动注册） ----------
    public int registerDelaySeconds() { return cfg.getInt("register.delay-seconds", 2); }
    /** 自动注册/登录成功后给基岩玩家的一条提示；留空则不发。 */
    public String registerAutoMessage() { return c("register.auto-message", ""); }
    /** 随机密码长度；AuthMe 限制 6~26 位，这里做钳制。 */
    public int registerPasswordLength() {
        int n = cfg.getInt("register.password-length", 16);
        return Math.max(6, Math.min(26, n));
    }
    /** 是否对未注册的基岩玩家自动注册（关闭则基岩新玩家不会自动建号）。 */
    public boolean registerAutoEnabled() { return cfg.getBoolean("register.auto-register", true); }
    /** 是否对已注册的基岩玩家每次进服自动登录。 */
    public boolean registerAutoLogin() { return cfg.getBoolean("register.auto-login", true); }

    // ---------- TPA ----------
    public int tpaPollSeconds() { return Math.max(1, cfg.getInt("tpa.poll-seconds", 1)); }
    public int tpaTimeoutSeconds() { return Math.max(5, cfg.getInt("tpa.request-timeout-seconds", 120)); }
    public String tpaTitle() { return c("tpa.title", "传送请求"); }
    public String tpaContent() { return c("tpa.content", "{accent}{sender}§r {text}{verb}，是否接受？"); }
    public String tpaVerbHere() { return c("tpa.verb-here", "请求前往你的位置"); }
    public String tpaVerbTo() { return c("tpa.verb-to", "请求传送到他身边"); }
    public String tpaAccept() { return c("tpa.button-accept", "接受"); }
    public String tpaDeny() { return c("tpa.button-deny", "拒绝"); }

    // ---------- 假玩家 ----------
    public int fakeAmount() { return Math.max(0, cfg.getInt("fake-players.amount", 1)); }
    public boolean fakeShowTab() { return cfg.getBoolean("fake-players.show-in-tab", true); }
    public boolean fakeShowList() { return cfg.getBoolean("fake-players.show-in-server-list", true); }
    public List<String> fakeNames() { return cfg.getStringList("fake-players.random-names"); }

    // ---------- 表单显示 ----------
    public boolean formIconsEnabled() { return cfg.getBoolean("menu-form.icons-enabled", false); }
    /** 按钮行间距：在按钮文字后追加的换行符数量，0=不加。 */
    public int buttonSpacing() { return Math.max(0, Math.min(3, cfg.getInt("menu-form.button-spacing", 1))); }
    public String formIconType() {
        String t = c("menu-form.icon-type", "URL").toUpperCase();
        return (t.equals("URL") ? "URL" : "PATH");
    }
    public String defaultCategoryIcon(String key) {
        return c("menu-form.default-icons." + key, c("menu-form.default-icons._fallback", ""));
    }

    // ---------- TPA 拒绝文案 ----------
    public String tpaDenySenderMessage() {
        return c("tpa.deny-sender-message", "{receiver} 拒绝了你的传送请求");
    }
    public String tpaDenyReceiverMessage() {
        return c("tpa.deny-receiver-message", "你拒绝了 {sender} 的传送请求");
    }

    // ---------- 菜单时钟（接管 GiveClock） ----------
    public boolean clockEnabled() { return cfg.getBoolean("menu-clock.enabled", true); }
    public boolean clockGiveOnJoin() { return cfg.getBoolean("menu-clock.give-on-join", true); }
    public String clockMaterial() { return c("menu-clock.item.material", "CLOCK").toUpperCase(); }
    public String clockName() { return c("menu-clock.item.name", "§r菜单"); }
    public List<String> clockLore() { return cfg.getStringList("menu-clock.item.lore"); }
    public String clockJavaCommand() { return c("menu-clock.java-command", "cd"); }
    public String clockTrMenuId() { return c("menu-clock.trmenu-menu-id", "main"); }
    public String clockDefaultType() {
        String t = c("menu-clock.default-type", "ask").toLowerCase();
        return (t.equals("java") || t.equals("bedrock")) ? t : "ask";
    }
    public boolean clockRememberChoice() { return cfg.getBoolean("menu-clock.remember-choice", true); }
    public String clockTitle() { return c("menu-clock.form.title", "{title}选择菜单类型"); }
    public String clockContent() { return c("menu-clock.form.content", "{text}选择你要打开的菜单类型"); }
    public String clockButtonJava() { return c("menu-clock.form.button-java", "Java 版菜单"); }
    public String clockButtonBedrock() { return c("menu-clock.form.button-bedrock", "基岩原生菜单"); }
    public String clockButtonDefault() { return c("menu-clock.form.button-default", "设置默认菜单类型"); }
    public String clockDefaultTitle() { return c("menu-clock.form.default-title", "{title}设置默认菜单"); }
    public String clockDefaultContent() { return c("menu-clock.form.default-content", "{text}此后使用菜单物品将不再询问"); }
    public String clockButtonAsk() { return c("menu-clock.form.button-ask", "每次询问"); }
    public String clockChoiceMessage() { return c("menu-clock.form.choice-message", "{accent}已保存默认菜单类型：{text}{type}"); }
    public boolean clockChatNotice() { return cfg.getBoolean("menu-clock.form.chat-notice", false); }
    public String clockJoinMessage() { return c("menu-clock.join-message", "{accent}[菜单] 你获得了一个菜单时钟!"); }
    public String clockFullMessage() { return c("menu-clock.full-message", "{back}[菜单] 背包已满，请腾出空间后重新登录"); }

    // ---------- 菜单 ----------
    public FileConfiguration menus() { return menus; }
}
