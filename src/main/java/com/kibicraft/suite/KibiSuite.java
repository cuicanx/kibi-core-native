package com.kibicraft.suite;

import com.kibicraft.suite.config.Settings;
import com.kibicraft.suite.feature.*;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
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
public final class KibiSuite extends JavaPlugin implements Listener {

    private Settings settings;
    private ScheduledExecutorService worker;

    private WelcomeFeature welcome;
    private RegisterFeature register;
    private TpaFeature tpa;
    private MenuFeature menu;
    private FakePlayersFeature fakePlayers;
    private StatsFeature stats;

    private boolean geyserReady = false;
    private boolean peReady = false;

    @Override
    public void onEnable() {
        getLogger().info("[kibi-core] 正在启用...");
        saveDefaultConfig();
        saveResource("menus.yml", false);
        settings = new Settings(this);
        worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "kibi-suite-worker");
            t.setDaemon(true);
            return t;
        });

        geyserReady = isPluginPresent("Geyser-Spigot");
        peReady = isPluginPresent("packetevents");
        getLogger().info("[kibi-core] Geyser=" + (geyserReady ? "就绪" : "缺失")
                + " / PacketEvents=" + (peReady ? "就绪" : "缺失"));

        welcome = new WelcomeFeature(this, settings);
        register = new RegisterFeature(this, settings);
        tpa = new TpaFeature(this, settings);
        menu = new MenuFeature(this, settings);
        fakePlayers = new FakePlayersFeature(this, settings);
        stats = new StatsFeature(this, settings);

        getServer().getPluginManager().registerEvents(this, this);

        // 启动 TPA 轮询（内部检查开关）
        tpa.start();

        registerCommands();

        // PacketEvents 软依赖延迟初始化
        if (settings.fakePlayersEnabled()) {
            if (peReady) {
                getServer().getPluginManager().registerEvents(fakePlayers, this);
                getServer().getScheduler().runTaskLater(this, fakePlayers::refresh, 20L);
            } else {
                worker.scheduleAtFixedRate(() -> {
                    if (!peReady && isPluginPresent("packetevents")) {
                        peReady = true;
                        getServer().getScheduler().runTask(this, () -> {
                            getServer().getPluginManager().registerEvents(fakePlayers, this);
                            fakePlayers.refresh();
                        });
                    }
                }, 1, 5, java.util.concurrent.TimeUnit.SECONDS);
            }
        }

        getLogger().info("§a[kibi-core] 已启用 —— 欢迎/注册/TPA/菜单/假玩家/统计 就绪");
    }

    @Override
    public void onDisable() {
        try {
            if (tpa != null) tpa.stop();
            if (welcome != null) welcome.stop();
            if (register != null) register.stop();
            if (stats != null) stats.stop();
            if (fakePlayers != null) fakePlayers.stop();
            if (worker != null) worker.shutdownNow();
        } catch (Throwable ignored) {
        }
        getLogger().info("[kibi-core] 已卸载");
    }

    private void registerCommands() {
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            Commands cmds = event.registrar();

            if (settings.menuEnabled()) {
                cmds.register(settings.menuCommand(), "心域物语菜单", List.of(),
                        new BasicCommand() {
                            @Override
                            public void execute(io.papermc.paper.command.brigadier.CommandSourceStack stack, String[] args) {
                                if (!(stack.getSender() instanceof Player p)) {
                                    stack.getSender().sendMessage("§c该命令只能由玩家使用。");
                                    return;
                                }
                                menu.open(p);
                            }
                        });
            }

            cmds.register(settings.adminCommand(), "kibi-core 管理（重载/统计/自检）", List.of("kibicore"),
                    new BasicCommand() {
                        @Override
                        public void execute(io.papermc.paper.command.brigadier.CommandSourceStack stack, String[] args) {
                            CommandSender sender = stack.getSender();
                            if (args.length == 0) { sendHelp(sender); return; }
                            switch (args[0].toLowerCase()) {
                                case "reload" -> {
                                    if (!sender.hasPermission("kibi.admin")) { noPerm(sender); return; }
                                    reloadAll();
                                    sender.sendMessage("§a[kibi-core] 配置已重载。");
                                }
                                case "stats" -> {
                                    if (!sender.hasPermission("kibi.admin")) { noPerm(sender); return; }
                                    stats.report(sender);
                                }
                                case "diag" -> {
                                    if (!sender.hasPermission("kibi.admin")) { noPerm(sender); return; }
                                    stats.diagnostics(sender);
                                }
                                default -> sendHelp(sender);
                            }
                        }
                    });
        });
    }

    private static void noPerm(CommandSender s) { s.sendMessage("§c权限不足。"); }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage("§9§l[kibi-core] §f心域物语核心套件");
        sender.sendMessage("§7/" + settings.adminCommand() + " reload §8- 重载配置");
        sender.sendMessage("§7/" + settings.adminCommand() + " stats §8- 进服统计");
        sender.sendMessage("§7/" + settings.adminCommand() + " diag §8- 基岩自检");
        sender.sendMessage("§7/" + settings.menuCommand() + " §8- 打开基岩菜单");
    }

    public void reloadAll() {
        settings.reload();
        welcome.reload();
        register.reload();
        tpa.reload();
        menu.reload();
        fakePlayers.reload();
        stats.reload();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (settings.statsEnabled()) stats.recordJoin(p.getName());
        boolean bedrock = geyserReady && GeyserBridge.isBedrock(p.getUniqueId());
        if (settings.welcomeEnabled() && (!settings.welcomeBedrockOnly() || bedrock)) {
            welcome.show(p.getUniqueId());
        }
        if (settings.registerEnabled() && bedrock) {
            int delay = settings.registerDelaySeconds();
            getServer().getScheduler().runTaskLater(this,
                    () -> register.offer(p.getUniqueId()), Math.max(1L, delay * 20L));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (settings.statsEnabled()) stats.recordQuit(event.getPlayer().getName());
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
