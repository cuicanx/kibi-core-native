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

    /**
     * 可传送领地列表：仅收录「玩家对该领地拥有 TELEPORT 权限」或「领地允许访客传送(TELEPORT flag)」的领地。
     *
     * <p>对应 Dominion 的 PriFlag {@code Flags.TELEPORT}。判定依据（与 /dominion tp 插件内部一致）：
     * <ol>
     *   <li>拥有者/管理员/成员组通过 checkPrivilegeFlagSilence(dto, TELEPORT, player) 判定；</li>
     *   <li>访客开放通过 dto.getGuestFlagValue(TELEPORT) 判定。</li>
     * </ol>
     * 两项任一为 true 才收录，避免把「不可传送」的领地列进表单让玩家点了报错。
     */
    public static List<String> listTeleportable(Player player) {
        List<String> out = new ArrayList<>();
        if (player == null) return out;
        try {
            Object a = api();
            if (a == null) return out;
            ClassLoader cl = dominionLoader();

            // Flags.TELEPORT —— PriFlag 常量
            Class<?> flags = Class.forName("cn.lunadeer.dominion.api.dtos.flag.Flags", true, cl);
            Object teleportFlag = flags.getField("TELEPORT").get(null);
            Class<?> priFlagClass = Class.forName("cn.lunadeer.dominion.api.dtos.flag.PriFlag", true, cl);
            Class<?> dominionDtoClass = Class.forName("cn.lunadeer.dominion.api.dtos.DominionDTO", true, cl);

            Method checkMgr = a.getClass().getMethod("checkPrivilegeFlagSilence",
                    dominionDtoClass, priFlagClass, org.bukkit.entity.Player.class);
            Method guestFlag = dominionDtoClass.getMethod("getGuestFlagValue", priFlagClass);
            Method getTp = dominionDtoClass.getMethod("getTpLocation");
            Method getName = dominionDtoClass.getMethod("getName");
            Method getOwner = dominionDtoClass.getMethod("getOwner");
            Method getPlayerName = a.getClass().getMethod("getPlayerName", UUID.class);

            Method all = a.getClass().getMethod("getAllDominions");
            Object result = all.invoke(a);
            if (!(result instanceof Iterable<?> iterable)) return out;
            for (Object dto : iterable) {
                try {
                    // 未设置传送点的领地不可传送，直接跳过
                    if (getTp.invoke(dto) == null) continue;
                    boolean memberCan = Boolean.TRUE.equals(checkMgr.invoke(a, dto, teleportFlag, player));
                    boolean guestCan = Boolean.TRUE.equals(guestFlag.invoke(dto, teleportFlag));
                    // 拥有者总是可传送（覆盖 checkPrivilegeFlagSilence 对 owner 判定异常的情况）
                    Object owner = getOwner.invoke(dto);
                    boolean ownerCan = owner instanceof UUID u && u.equals(player.getUniqueId());
                    if (!memberCan && !guestCan && !ownerCan) continue;

                    String name = (String) getName.invoke(dto);
                    if (name == null || name.isBlank()) continue;
                    String ownerName = "";
                    if (owner instanceof UUID u) {
                        Object n = getPlayerName.invoke(a, u);
                        ownerName = n instanceof String s ? s : Bukkit.getOfflinePlayer(u).getName();
                    }
                    out.add(ownerName == null || ownerName.isBlank() ? name : name + " (" + ownerName + ")");
                } catch (Throwable ignored) { }
            }
        } catch (Throwable t) {
            KibiSuite.warn("[领地] 读取可传送领地失败: " + t);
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
