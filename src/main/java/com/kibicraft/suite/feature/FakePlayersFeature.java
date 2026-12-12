package com.kibicraft.suite.feature;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.player.PlayerManager;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;
import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import com.destroystokyo.paper.profile.PlayerProfile;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/** 假玩家系统（从 FakePlayers-PE 完整迁移）：TAB 列表 + 服务器列表人数/悬停名单。 */
public final class FakePlayersFeature implements Listener {
    private final KibiSuite plugin;
    private final Settings settings;
    private final List<String> activeFakeNames = new ArrayList<>();
    private PlayerManager pm;

    public FakePlayersFeature(KibiSuite plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public void reload() { refresh(); }
    public void stop() { clearAll(); }

    private void ensurePm() {
        if (pm == null) {
            try {
                if (PacketEvents.getAPI() != null) pm = PacketEvents.getAPI().getPlayerManager();
            } catch (Throwable ignored) { }
        }
    }

    public void refresh() {
        clearAll();
        activeFakeNames.clear();
        if (!settings.fakePlayersEnabled()) return;
        List<String> names = settings.fakeNames();
        if (names.isEmpty()) return;
        int amount = settings.fakeAmount();
        for (int i = 0; i < amount; i++) {
            String base = names.get(i % names.size());
            String name = base;
            int n = 1;
            while (activeFakeNames.contains(name)) name = base + " " + (n++);
            activeFakeNames.add(name);
        }
        ensurePm();
        if (pm != null && settings.fakeShowTab()) {
            for (Player p : Bukkit.getOnlinePlayers()) addFakes(p);
        }
    }

    private void addFakes(Player viewer) {
        if (pm == null || activeFakeNames.isEmpty()) return;
        EnumSet<WrapperPlayServerPlayerInfoUpdate.Action> actions = EnumSet.of(
                WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER,
                WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LISTED,
                WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LATENCY,
                WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_GAME_MODE);
        List<WrapperPlayServerPlayerInfoUpdate.PlayerInfo> entries = new ArrayList<>();
        for (String name : activeFakeNames) {
            UUID uuid = UUID.nameUUIDFromBytes(name.getBytes());
            UserProfile profile = new UserProfile(uuid, name);
            WrapperPlayServerPlayerInfoUpdate.PlayerInfo info =
                    new WrapperPlayServerPlayerInfoUpdate.PlayerInfo(profile);
            info.setListed(true);
            info.setLatency(20);
            info.setGameMode(GameMode.SURVIVAL);
            entries.add(info);
        }
        pm.sendPacket(viewer, new WrapperPlayServerPlayerInfoUpdate(actions, entries));
    }

    private void clearAll() {
        if (pm == null || activeFakeNames.isEmpty()) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            for (String name : activeFakeNames) {
                UUID uuid = UUID.nameUUIDFromBytes(name.getBytes());
                pm.sendPacket(p, new WrapperPlayServerPlayerInfoRemove(uuid));
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!settings.fakePlayersEnabled() || !settings.fakeShowTab()) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            ensurePm();
            if (pm != null && !activeFakeNames.isEmpty()) addFakes(event.getPlayer());
        }, 20L);
    }

    @EventHandler
    public void onPing(PaperServerListPingEvent event) {
        if (!settings.fakePlayersEnabled() || !settings.fakeShowList()) return;
        // 服务器列表是"高危"路径：任何异常都会导致客户端拿不到完整 MOTD/人数，故整体兜底。
        try {
            if (activeFakeNames.isEmpty()) refresh();
            int added = 0;
            for (String name : activeFakeNames) {
                PlayerProfile profile = buildProfile(name);
                if (profile == null) continue;
                event.getPlayerSample().add(profile);
                added++;
            }
            event.setNumPlayers(Bukkit.getOnlinePlayers().size() + added);
        } catch (Throwable t) {
            KibiSuite.error("[假玩家] 服务器列表注入失败（不影响玩家进服）", t);
        }
    }

    /**
     * 26.x 起 {@code Bukkit.createProfile(UUID,String)} 会校验名字字符（仅允许 [A-Za-z0-9_]），
     * 装饰性假人名（如 "[ 管理员 ] EnwnrEye"）会抛 IllegalArgumentException。
     * 优先用 Paper 的 {@code createProfileExact}（跳过校验、保留展示名），失败再退回清洗后的合法名。
     */
    private static PlayerProfile buildProfile(String name) {
        UUID uuid = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        try {
            return Bukkit.createProfileExact(uuid, name);
        } catch (Throwable ignored) { }
        String safe = sanitizeName(name);
        if (safe == null) return null;
        try {
            return Bukkit.createProfile(uuid, safe);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 把装饰性名字清洗成 Mojang 合法名（只留字母/数字/下划线，最长 16 位）；无可留字符时返回 null。 */
    private static String sanitizeName(String raw) {
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < raw.length() && sb.length() < 16; i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_') {
                sb.append(c);
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }
}
