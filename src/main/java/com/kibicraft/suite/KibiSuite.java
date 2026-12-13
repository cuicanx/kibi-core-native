package com.kibicraft.suite;

import com.kibicraft.suite.config.Settings;
import com.kibicraft.suite.feature.*;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/**
 * KibiSuite —— 心域物语核心套件（原生 Paper 插件，paper-plugin.yml 现代格式）。
 *
 * 合并了原 kibi-core（Geyser extension）与 FakePlayers-PE 的全部功能：
 *   - 首次进服欢迎表单（Bedrock Cumulus）
 *   - 首次注册表单（对接 AuthMe）
 *   - TPA 请求弹窗（对接 JustTPA，已修复二次请求不弹）
 *   - /gmenu 基岩表单菜单（原生命令，已修复不弹）
 *   - 假玩家（PacketEvents：TAB + 服务器列表人数/悬停）
 *   - 进服统计 + 基岩自检
 *
 * 所有功能在 config.yml / menus.yml 里可自由开关，配置中文本土化。
 * 采用 paper-plugin.yml + JavaPlugin 继承（服务器已验证该模式可用，如 MiniMOTD），
 * 命令走 Brigadier 动态注册。
 */
@SuppressWarnings("UnstableApiUsage")
public final class KibiSuite extends JavaPlugin implements Listener, TabExecutor {

    private Settings settings;
    private ScheduledExecutorService worker;

    private WelcomeFeature welcome;
    private RegisterFeature register;
    private TpaFeature tpa;
    private MenuFeature menu;
    private MenuClockFeature menuClock;
    private FakePlayersFeature fakePlayers;
    private StatsFeature stats;

    private boolean geyserReady = false;
    private boolean peReady = false;

    /** 调试日志：仅在 debug.enabled=true 时输出，可热重载或 /kibi-core debug 开启。 */
    public static void debug(String message) {
        try {
            KibiSuite p = org.bukkit.plugin.java.JavaPlugin.getPlugin(KibiSuite.class);
            if (p != null && p.settings != null && p.settings.debugEnabled()) {
                p.getLogger().info("[DEBUG][kibi-core] " + message);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 常规警告：始终简要输出；详细堆栈只在 debug 模式输出。 */
    public static void warn(String message) {
        try {
            KibiSuite p = org.bukkit.plugin.java.JavaPlugin.getPlugin(KibiSuite.class);
            if (p != null) p.getLogger().warning("[kibi-core] " + message);
            else Bukkit.getLogger().warning("[kibi-core] " + message);
        } catch (Throwable ignored) {
        }
    }

    /** 错误：一行摘要始终输出；完整堆栈仅 debug 模式。 */
    public static void error(String context, Throwable t) {
        String brief = context + "：" + (t == null ? "未知错误" : t.getClass().getSimpleName()
                + (t.getMessage() == null ? "" : ": " + t.getMessage()));
        warn(brief);
        if (t != null) debug("详细堆栈 " + context + ": " + java.util.Arrays.toString(t.getStackTrace()));
    }

    @Override
    public void onEnable() {
        KibiSuite.debug("[kibi-core] 正在启用...");
        saveDefaultConfig();
        // 已存在时不调用 saveResource，避免 Paper 打印 "Could not save menus.yml" 噪音
        if (!new java.io.File(getDataFolder(), "menus.yml").exists()) saveResource("menus.yml", false);
        settings = new Settings(this);
        // worker 线程按需创建：仅当 PacketEvents 延迟加载探测确有必要才 new，避免空转常驻线程。
        // 见下方 packetevents 软依赖分支中的 ensureWorker()。

        geyserReady = isPluginPresent("Geyser-Spigot");
        peReady = isPluginPresent("packetevents");
        KibiSuite.debug("[kibi-core] Geyser=" + (geyserReady ? "就绪" : "缺失")
                + " / PacketEvents=" + (peReady ? "就绪" : "缺失"));

        welcome = new WelcomeFeature(this, settings);
        register = new RegisterFeature(this, settings);
        tpa = new TpaFeature(this, settings);
        menu = new MenuFeature(this, settings);
        menuClock = new MenuClockFeature(this, settings);
        fakePlayers = new FakePlayersFeature(this, settings);
        stats = new StatsFeature(this, settings);

        getServer().getPluginManager().registerEvents(this, this);

        // 启动 TPA 轮询（内部检查开关）
        tpa.start();
        menuClock.start();

        registerCommands();

        // PacketEvents 软依赖延迟初始化
        if (settings.fakePlayersEnabled()) {
            if (peReady) {
                getServer().getPluginManager().registerEvents(fakePlayers, this);
                getServer().getScheduler().runTaskLater(this, fakePlayers::refresh, 20L);
            } else {
                ensureWorker().scheduleWithFixedDelay(() -> {
                    if (!peReady && isPluginPresent("packetevents")) {
                        peReady = true;
                        getServer().getScheduler().runTask(this, () -> {
                            getServer().getPluginManager().registerEvents(fakePlayers, this);
                            fakePlayers.refresh();
                        });
                        // 探测到 PE 后不再需要轮询，停掉并释放 worker 线程
                        if (worker != null) { worker.shutdownNow(); worker = null; }
                    }
                }, 1, 5, java.util.concurrent.TimeUnit.SECONDS);
            }
        }

        getLogger().info("§a[kibi-core] 已启用 —— 欢迎/注册/TPA/菜单/假玩家/统计 就绪");
        debug("debug 模式=" + settings.debugEnabled() + "（/kibi-core debug on|off 可切换，改 config.yml 后 reload 亦可）");
    }

    @Override
    public void onDisable() {
        try {
            if (tpa != null) tpa.stop();
            if (welcome != null) welcome.stop();
            if (register != null) register.stop();
            if (stats != null) stats.stop();
            if (menuClock != null) menuClock.stop();
            if (fakePlayers != null) fakePlayers.stop();
            if (worker != null) worker.shutdownNow();
        } catch (Throwable ignored) {
        }
        getLogger().info("[kibi-core] 已卸载");
    }

    private void registerCommands() {
        // 用 plugin.yml 声明 + setExecutor：PlugMan 热重载会重新绑定，Brigadier 动态注册则不会。
        org.bukkit.command.PluginCommand menuCmd = getCommand("gmenu");
        if (menuCmd != null) menuCmd.setExecutor(this);
        org.bukkit.command.PluginCommand menuSetCmd = getCommand("menuset");
        if (menuSetCmd != null) menuSetCmd.setExecutor(this);
        org.bukkit.command.PluginCommand adminCmd = getCommand("kibi-core");
        if (adminCmd != null) adminCmd.setExecutor(this);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase();
        if (name.equals("gmenu")) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("§c该命令只能由玩家使用。");
                return true;
            }
            if (!settings.menuEnabled()) {
                sender.sendMessage("§c菜单功能已在配置中关闭。");
                return true;
            }
            menu.open(p);
            return true;
        }
        if (name.equals("menuset")) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("§c该命令只能由玩家使用。");
                return true;
            }
            if (menuClock != null) menuClock.openDefaultForm(p);
            return true;
        }
        if (name.equals("kibi-core")) {
            if (args.length == 0) { sendHelp(sender); return true; }
            switch (args[0].toLowerCase()) {
                case "reload" -> {
                    if (!sender.hasPermission("kibi.admin")) { noPerm(sender); return true; }
                    reloadAll();
                    sender.sendMessage("§a[kibi-core] 配置已重载。");
                }
                case "stats" -> {
                    if (!sender.hasPermission("kibi.admin")) { noPerm(sender); return true; }
                    stats.report(sender);
                }
                case "diag" -> {
                    if (!sender.hasPermission("kibi.admin")) { noPerm(sender); return true; }
                    stats.diagnostics(sender);
                }
                case "debug" -> {
                    if (!sender.hasPermission("kibi.admin")) { noPerm(sender); return true; }
                    boolean on = args.length < 2 || !args[1].equalsIgnoreCase("off");
                    settings.setDebugEnabled(on);
                    sender.sendMessage("§a[kibi-core] 调试模式已" + (on ? "开启" : "关闭") + "，日志将写入 logs/latest.log");
                    debug("调试模式切换为 " + on);
                }
                default -> sendHelp(sender);
            }
            return true;
        }
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("kibi-core") && args.length == 1) {
            return java.util.Arrays.asList("reload", "stats", "diag", "debug");
        }
        return List.of();
    }

    private static void noPerm(CommandSender s) { s.sendMessage("§c权限不足。"); }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage("§9§l[kibi-core] §f心域物语核心套件");
        sender.sendMessage("§7/" + settings.adminCommand() + " reload §8- 重载配置");
        sender.sendMessage("§7/" + settings.adminCommand() + " stats §8- 进服统计");
        sender.sendMessage("§7/" + settings.adminCommand() + " diag §8- 基岩自检");
        sender.sendMessage("§7/" + settings.adminCommand() + " debug on|off §8- 调试日志开关");
        sender.sendMessage("§7/menuset §8- 基岩版重设默认菜单类型");
        sender.sendMessage("§7/" + settings.menuCommand() + " §8- 打开基岩菜单");
    }

    public void reloadAll() {
        settings.reload();
        welcome.reload();
        register.reload();
        tpa.reload();
        menu.reload();
        menuClock.reload();
        fakePlayers.reload();
        stats.reload();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (settings.statsEnabled()) stats.recordJoin(p.getName());
        // 基岩判定用 UUID 前缀（RegisterFeature 内部实现），不依赖 Geyser session 是否已建立——
        // PlayerJoinEvent 时 Geyser session 可能还没就绪，用 GeyserApi.isBedrockPlayer 会误判为 false，
        // 这正是旧版注册表单不弹的根因。
        boolean bedrock = p.getUniqueId().toString().startsWith("00000000-0000-0000-0009-");
        if (settings.welcomeEnabled() && (!settings.welcomeBedrockOnly() || bedrock)) {
            welcome.show(p.getUniqueId());
        }
        // 注册表单：延迟若干秒后由 RegisterFeature 内部再次判定并弹窗（内部用 UUID 前缀 + Geyser API 双判定）
        if (settings.registerEnabled()) {
            int delay = settings.registerDelaySeconds();
            getServer().getScheduler().runTaskLater(this,
                    () -> register.offer(p.getUniqueId()), Math.max(1L, delay * 20L));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (settings.statsEnabled()) stats.recordQuit(event.getPlayer().getName());
    }

    /** 按需创建守护 worker 线程（仅 PacketEvents 延迟加载探测会用）。 */
    private synchronized ScheduledExecutorService ensureWorker() {
        if (worker == null || worker.isShutdown()) {
            worker = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "kibi-suite-worker");
                t.setDaemon(true);
                return t;
            });
        }
        return worker;
    }

    private boolean isPluginPresent(String name) {
        try { return Bukkit.getPluginManager().getPlugin(name) != null; }
        catch (Throwable t) { return false; }
    }

    /** 供各功能模块查询依赖是否安装。 */
    public boolean isPluginPresentSafe(String name) { return isPluginPresent(name); }

    public boolean isGeyserReady() { return geyserReady; }
    public Settings settings() { return settings; }
}
