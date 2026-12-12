package com.kibicraft.suite;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.function.Consumer;

/**
 * 通过反射打开 TrMenu 菜单，避免静态依赖其被重定位的包名。
 *
 * <p>背景：cd 是 TrMenu 的「绑定命令」，只在 PlayerCommandPreprocessEvent 中捕获。
 * Player.performCommand("cd") 不会触发该事件，因此基岩玩家在表单里选择
 * 「Java 版菜单」时，直接 performCommand("cd") 是无效的。
 * 这里改为调用 TrMenu 公开 API：TrMenuAPI.getMenuById(id).open(player, ...)。</p>
 *
 * <p>包名在发行版里可能是 trplugins.menu 或 me.arasple.mc.trmenu，
 * 所以只按「简单类名 + 方法签名」匹配，不写死全限定名。</p>
 */
public final class TrMenuOpener {
    private TrMenuOpener() {}

    /** 尝试打开指定 ID 的 TrMenu 菜单；返回是否成功。 */
    public static boolean open(Player player, String menuId) {
        if (player == null) return false;
        try {
            if (Bukkit.getPluginManager().getPlugin("TrMenu") == null) return false;

            Class<?> apiClass = findClassBySimpleName("TrMenuAPI");
            if (apiClass == null) return false;

            // TrMenuAPI.INSTANCE 或 getMenuById 静态方法
            Object api = null;
            try {
                api = apiClass.getField("INSTANCE").get(null);
            } catch (Throwable ignored) { }
            Method getMenu = findMethod(apiClass, "getMenuById", String.class);
            if (getMenu == null) return false;
            Object menu = api != null ? getMenu.invoke(api, menuId) : getMenu.invoke(null, menuId);
            if (menu == null) {
                KibiSuite.warn("[菜单] TrMenu 未找到菜单 ID: " + menuId);
                return false;
            }

            // menu.open(Player, Integer, Reason, Consumer)
            Class<?> reasonEnum = findClassBySimpleName("Reason");
            Object reason = null;
            if (reasonEnum != null && reasonEnum.isEnum()) {
                for (Object c : reasonEnum.getEnumConstants()) {
                    if ("BINDING_COMMANDS".equals(((Enum<?>) c).name())) { reason = c; break; }
                }
                if (reason == null) reason = reasonEnum.getEnumConstants()[0];
            }
            Consumer<Object> noop = t -> { };
            Method open = null;
            for (Method m : menu.getClass().getMethods()) {
                if (!m.getName().equals("open") || m.getParameterCount() != 4) continue;
                Class<?>[] p = m.getParameterTypes();
                if (!p[0].isInstance(player)) continue;
                if (Consumer.class.isAssignableFrom(p[3])) { open = m; break; }
            }
            if (open == null) {
                KibiSuite.warn("[菜单] TrMenu Menu.open 签名未匹配");
                return false;
            }
            open.invoke(menu, player, 0, reason, noop);
            KibiSuite.debug("[菜单] 已通过 TrMenu API 打开: " + menuId);
            return true;
        } catch (Throwable t) {
            KibiSuite.warn("[菜单] TrMenu API 打开失败: " + t);
            return false;
        }
    }

    private static Class<?> findClassBySimpleName(String simple) {
        String[] guesses = {
                "me.arasple.mc.trmenu.api." + simple,
                "trplugins.menu.api." + simple,
                "me.arasple.mc.trmenu.api.event.MenuOpenEvent$" + simple,
                "trplugins.menu.api.event.MenuOpenEvent$" + simple
        };
        // 优先用 TrMenu 插件自己的类加载器，避免隔离/依赖解析问题。
        ClassLoader loader = null;
        try {
            org.bukkit.plugin.Plugin tr = Bukkit.getPluginManager().getPlugin("TrMenu");
            if (tr != null) loader = tr.getClass().getClassLoader();
        } catch (Throwable ignored) { }
        for (String g : guesses) {
            try {
                if (loader != null) return Class.forName(g, true, loader);
            } catch (Throwable ignored) { }
            try { return Class.forName(g); } catch (Throwable ignored) { }
        }
        return null;
    }

    private static Method findMethod(Class<?> c, String name, Class<?>... params) {
        try { return c.getMethod(name, params); } catch (Throwable ignored) { }
        for (Method m : c.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == params.length) return m;
        }
        return null;
    }
}
