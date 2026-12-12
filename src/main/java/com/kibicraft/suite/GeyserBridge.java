package com.kibicraft.suite;

import org.geysermc.api.GeyserApiBase;
import org.geysermc.geyser.api.GeyserApi;

import java.util.UUID;

/** Geyser 官方 API 桥接（原生插件直接引用，无需反射）。 */
public final class GeyserBridge {
    private GeyserBridge() {}

    public static GeyserApiBase api() {
        try { return GeyserApi.api(); }
        catch (Throwable t) { return null; }
    }

    public static boolean available() { return api() != null; }

    public static boolean isBedrock(UUID uuid) {
        if (uuid == null) return false;
        try {
            GeyserApiBase a = api();
            return a != null && a.isBedrockPlayer(uuid);
        } catch (Throwable t) { return false; }
    }

    public static boolean sendForm(UUID uuid, org.geysermc.cumulus.form.Form form) {
        try {
            GeyserApiBase a = api();
            return a != null && a.sendForm(uuid, form);
        } catch (Throwable t) { return false; }
    }

    /** 通过 Geyser session 发聊天消息（基岩端可靠）。 */
    public static void message(UUID uuid, String msg) {
        try {
            if (org.bukkit.Bukkit.getPlayer(uuid) != null) {
                org.bukkit.Bukkit.getPlayer(uuid).sendMessage(msg);
            }
        } catch (Throwable ignored) {
        }
    }
}
