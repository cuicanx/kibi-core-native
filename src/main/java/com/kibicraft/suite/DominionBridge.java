package com.kibicraft.suite;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Dominion 领地 API 的反射封装，避免硬依赖其版本化包。
 * 提供：全服领地名列表、某玩家的领地名列表（用于基岩表单下拉框）。
 */
public final class DominionBridge {
    private DominionBridge() {}

    private static ClassLoader dominionLoader() {
        org.bukkit.plugin.Plugin p = Bukkit.getPluginManager().getPlugin("Dominion-AntiDup622");
        if (p == null) p = Bukkit.getPluginManager().getPlugin("Dominion");
        return p != null ? p.getClass().getClassLoader() : DominionBridge.class.getClassLoader();
    }

    private static Object api() {
        try {
            ClassLoader cl = dominionLoader();
            Class<?> c = Class.forName("cn.lunadeer.dominion.api.DominionAPI", true, cl);
            Method getInstance = c.getMethod("getInstance");
            return getInstance.invoke(null);
        } catch (Throwable t) {
            KibiSuite.debug("[领地] DominionAPI 不可用: " + t);
            return null;
        }
    }

    public static boolean available() { return api() != null; }

    /** 领地名 + 拥有者显示名，按 "名称 (拥有者)" 排列。 */
    public static List<String> listNames(UUID ownerFilter) {
        List<String> out = new ArrayList<>();
        try {
            Object a = api();
            if (a == null) return out;
            Method m;
            Object result;
            if (ownerFilter == null) {
                m = a.getClass().getMethod("getAllDominions");
                result = m.invoke(a);
            } else {
                m = a.getClass().getMethod("getAllDominionsOfPlayer", UUID.class);
                result = m.invoke(a, ownerFilter);
            }
            if (!(result instanceof Iterable<?> iterable)) return out;
            for (Object dto : iterable) {
                try {
                    String name = (String) dto.getClass().getMethod("getName").invoke(dto);
                    Object owner = dto.getClass().getMethod("getOwner").invoke(dto);
                    String ownerName = "";
                    if (owner instanceof UUID u) {
                        Method getPlayerName = a.getClass().getMethod("getPlayerName", UUID.class);
                        Object n = getPlayerName.invoke(a, u);
                        ownerName = n instanceof String s ? s : Bukkit.getOfflinePlayer(u).getName();
                    }
                    if (name != null && !name.isBlank()) {
                        out.add(ownerName == null || ownerName.isBlank() ? name : name + " (" + ownerName + ")");
                    }
                } catch (Throwable ignored) { }
            }
        } catch (Throwable t) {
            KibiSuite.warn("[领地] 读取领地列表失败: " + t);
        }
        return out;
    }

    /** 从 "名称 (拥有者)" 显示串里提取纯领地名（传送命令用）。 */
    public static String pureName(String display) {
        if (display == null) return "";
        int i = display.lastIndexOf(" (");
        return (i > 0) ? display.substring(0, i) : display;
    }
}
