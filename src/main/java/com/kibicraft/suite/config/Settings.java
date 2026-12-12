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
        tokens.put("title", c("theme.title", "§9§l"));
        tokens.put("accent", c("theme.accent", "§b"));
        tokens.put("text", c("theme.text", "§7"));
        tokens.put("highlight", c("theme.highlight", "§f"));
        tokens.put("primary", c("theme.primary", "§a§l"));
        tokens.put("secondary", c("theme.secondary", "§8§l"));
        tokens.put("back", c("theme.back", "§c§l"));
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

    // ---------- 命令 ----------
    public String menuCommand() { return c("commands.menu", "gmenu"); }
    public String adminCommand() { return c("commands.admin", "kibi-core"); }

    // ---------- 欢迎 ----------
    public boolean welcomeBedrockOnly() { return cfg.getBoolean("welcome.bedrock-only", true); }
    public List<String> welcomeContent() { return cfg.getStringList("welcome.content"); }
    public String welcomeJoin() { return c("welcome.button-join", "加入玩家群"); }
    public String welcomeWeb() { return c("welcome.button-web", "访问官网"); }
    public String welcomeOk() { return c("welcome.button-ok", "知道了"); }

    // ---------- 注册 ----------
    public int registerMinLen() { return Math.max(4, cfg.getInt("register.min-password-length", 6)); }
    public int registerDelaySeconds() { return cfg.getInt("register.delay-seconds", 2); }
    public String registerTitle() { return c("register.title", "注册账户"); }
    public String registerLabel() { return c("register.label", "首次游玩请设置密码。"); }
    public String registerPw() { return c("register.input-password", "密码"); }
    public String registerConfirm() { return c("register.input-confirm", "确认密码"); }
    public String registerPwPh() { return c("register.placeholder-password", "请输入密码"); }
    public String registerConfirmPh() { return c("register.placeholder-confirm", "请再次输入密码"); }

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

    // ---------- 菜单 ----------
    public FileConfiguration menus() { return menus; }
}
