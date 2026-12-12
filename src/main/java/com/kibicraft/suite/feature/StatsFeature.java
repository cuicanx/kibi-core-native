package com.kibicraft.suite.feature;

import com.kibicraft.suite.CumulusForms;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/** 进服/断线统计 + 基岩自检（从旧 StatsStore + Diagnostics 迁移）。 */
public final class StatsFeature {
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final KibiSuite plugin;
    private final Settings settings;
    private final Path logPath;
    private final Map<String, Integer> quitReasons = new ConcurrentHashMap<>();
    private int joins = 0, quits = 0;

    public StatsFeature(KibiSuite plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.logPath = plugin.getDataFolder().toPath().resolve("kibi-stats.log");
    }

    public void reload() { }
    public void stop() { }

    public synchronized void recordJoin(String name) {
        joins++;
        append("JOIN\t" + name);
    }

    public synchronized void recordQuit(String name) {
        quits++;
        append("QUIT\t" + name);
    }

    private void append(String line) {
        try {
            Files.createDirectories(logPath.getParent());
            Files.writeString(logPath, LocalDateTime.now().format(TS) + "\t" + line + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { }
    }

    public void report(CommandSender sender) {
        if (!settings.statsEnabled()) {
            sender.sendMessage("§c统计功能已在配置中关闭。");
            return;
        }
        sender.sendMessage("§9§l=== 心域物语 · 基岩统计 ===");
        sender.sendMessage("§7累计进服: §f" + joins + "   §7累计离线: §f" + quits);
        sender.sendMessage("§7当前在线: §f" + Bukkit.getOnlinePlayers().size());
        sender.sendMessage("§7统计文件: §fkibi-stats.log");
    }

    public void diagnostics(CommandSender sender) {
        if (!settings.diagnosticsEnabled()) {
            sender.sendMessage("§c自检功能已在配置中关闭。");
            return;
        }
        sender.sendMessage("§9§l=== 心域物语 · 插件自检 ===");
        sender.sendMessage("§7服务器: §f" + Bukkit.getBukkitVersion());
        sender.sendMessage("§7Geyser: §f" + (plugin.isPluginPresentSafe("Geyser-Spigot") ? "已安装" : "缺失"));
        sender.sendMessage("§7PacketEvents: §f" + (plugin.isPluginPresentSafe("packetevents") ? "已安装" : "缺失"));
        sender.sendMessage("§7JustTPA: §f" + (plugin.isPluginPresentSafe("JustTPA") ? "已安装" : "缺失"));
        sender.sendMessage("§7AuthMe: §f" + (plugin.isPluginPresentSafe("AuthMe") ? "已安装" : "缺失"));
        // 表单类加载器自检：确认 Cumulus 来自 Geyser 而非 Floodgate，避免 sendForm LinkageError
        try {
            Object probe = CumulusForms.simple("kibi-core 自检", "表单类加载器检查",
                    List.of("确定"), List.of("PATH:textures/items/compass"), id -> { });
            sender.sendMessage("§7表单构造: §f" + (probe == null ? "失败"
                    : "成功 (" + probe.getClass().getName() + " / " + probe.getClass().getClassLoader() + ")"));
        } catch (Throwable t) {
            sender.sendMessage("§7表单构造: §c异常 " + t);
        }
        List<String> hosts = List.of("api.minecraftservices.com", "sessionserver.mojang.com", "textures.minecraft.net");
        sender.sendMessage("§9-- 皮肤端点 DNS --");
        for (String h : hosts) {
            try {
                sender.sendMessage("§7" + h + ": §f" + java.net.InetAddress.getAllByName(h)[0].getHostAddress());
            } catch (Exception e) {
                sender.sendMessage("§7" + h + ": §c解析失败");
            }
        }
        sender.sendMessage("§7检测时间: §f" + LocalDateTime.now().format(TS));
    }
}
