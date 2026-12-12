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
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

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
        if (activeFakeNames.isEmpty()) refresh();
        event.setNumPlayers(Bukkit.getOnlinePlayers().size() + activeFakeNames.size());
        for (String name : activeFakeNames) {
            UUID uuid = UUID.nameUUIDFromBytes(name.getBytes());
            event.getPlayerSample().add(Bukkit.createProfile(uuid, name));
        }
    }
}
