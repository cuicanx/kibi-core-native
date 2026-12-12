package com.kibicraft.suite.feature;

import com.kibicraft.suite.GeyserBridge;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * 基岩玩家无感注册/登录，对接服务器现有 AuthMe（AuthMeReReloaded）。
 *
 * 基岩玩家不走 AuthMe 的 /register（那需要 captcha 验证码，基岩无 GUI 输入不便），
 * 而是：检测到未注册的基岩玩家 → 自动生成一个随机密码 → 调用
 * AuthMeApi.forceRegister（API 注册路径，天然绕过 captcha）+ forceLogin，
 * 玩家全程无需任何输入。已注册的基岩玩家每次进服自动 forceLogin。
 * Java 玩家的 captcha / 密码注册流程完全不变。
 */
public final class RegisterFeature {
    private final KibiSuite plugin;
    private final Settings settings;

    /** floodgate 基岩玩家的 UUID 前缀（实测 .HaooXuan = 00000000-0000-0000-0009-...） */
    private static final String FLOODGATE_PREFIX = "00000000-0000-0000-0009-";

    public RegisterFeature(KibiSuite plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public void reload() { }
    public void stop() { }

    /** 判定基岩：UUID 前缀优先（最可靠），Geyser API 辅助。 */
    private boolean isBedrock(UUID uuid) {
        if (uuid == null) return false;
        if (uuid.toString().startsWith(FLOODGATE_PREFIX)) return true;
        return GeyserBridge.isBedrock(uuid);
    }

    /**
     * 基岩玩家进服时调用：未注册则随机密码自动注册，已注册则自动登录。
     * 全程无 GUI、无需玩家输入。
     */
    public void offer(UUID uuid) {
        if (uuid == null) return;
        if (!isBedrock(uuid)) {
            KibiSuite.debug("[注册] " + uuid + " 非基岩，跳过");
            return;
        }
        Player player = plugin.getServer().getPlayer(uuid);
        if (player == null) {
            KibiSuite.warn("[注册] " + uuid + " 玩家不在线，跳过");
            return;
        }
        Object authme = authmeApi();
        if (authme == null) {
            KibiSuite.warn("[注册] AuthMeApi 未找到，跳过");
            return;
        }

        boolean registered = Boolean.TRUE.equals(
                callBoolObj(authme, "isRegistered", new Class<?>[]{String.class}, player.getName()));

        // 已注册：按配置决定是否每次进服自动登录
        if (registered) {
            if (!settings.registerAutoLogin()) {
                KibiSuite.debug("[注册] " + player.getName() + " 已注册，自动登录开关关闭，跳过");
                return;
            }
            boolean authed = Boolean.TRUE.equals(
                    callBoolObj(authme, "isAuthenticated", new Class<?>[]{Player.class}, player));
            if (!authed) {
                boolean ok = callVoidOk(authme, "forceLogin", new Class<?>[]{Player.class}, player);
                KibiSuite.debug("[注册] " + player.getName() + " 已注册，自动登录=" + ok);
            } else {
                KibiSuite.debug("[注册] " + player.getName() + " 已注册且已登录，跳过");
            }
            return;
        }

        // 未注册：按配置决定是否随机密码自动注册
        if (!settings.registerAutoEnabled()) {
            KibiSuite.debug("[注册] " + player.getName() + " 未注册，但自动注册开关关闭，跳过");
            return;
        }
        autoRegister(uuid, player, authme);
    }

    private void autoRegister(UUID uuid, Player player, Object authme) {
        try {
            // 随机密码：长度受配置约束（AuthMe 要求 6~26 位，默认 16 位）。
            // 用「大小写字母+数字」组合，确保满足任何密码强度规则；玩家永远走自动登录，无需记忆。
            int len = settings.registerPasswordLength();
            String pw = randomPassword(len);
            KibiSuite.debug("[注册] 基岩新玩家 " + player.getName() + " 自动注册中（随机密码 " + len + " 位）");

            // API_REGISTRATION 路径，绕过 captcha
            boolean invoked = callVoidOk(authme, "forceRegister",
                    new Class<?>[]{Player.class, String.class}, player, pw);
            if (!invoked) {
                invoked = Boolean.TRUE.equals(callBoolObj(authme, "registerPlayer",
                        new Class<?>[]{String.class, String.class}, player.getName(), pw));
            }
            // forceRegister 是 void，invoke 不抛异常即视为调用成功。
            // 注意：AuthMe 注册是异步落库，此处立即查 isRegistered 会误报 false，
            // 故不以同步查库作为成功判据，改为延迟 1 秒异步复核（仅日志提示）。
            if (!invoked) {
                KibiSuite.warn("[注册] " + player.getName() + " forceRegister 调用失败");
                return;
            }

            boolean logged = callVoidOk(authme, "forceLogin",
                    new Class<?>[]{Player.class}, player);
            KibiSuite.debug("[注册] " + player.getName() + " 自动注册成功，自动登录=" + logged);

            // 延迟复核是否真正落库（仅诊断，不影响主流程）
            final Object api = authme;
            final String pname = player.getName();
            plugin.getServer().getScheduler().runTaskLaterAsynchronously(plugin, () -> {
                boolean inDb = Boolean.TRUE.equals(
                        callBoolObj(api, "isRegistered", new Class<?>[]{String.class}, pname));
                KibiSuite.debug("[注册] 复核 " + pname + " 落库=" + inDb);
            }, 20L);

            String msg = settings.registerAutoMessage();
            if (msg != null && !msg.isBlank()) {
                GeyserBridge.message(uuid, msg);
            }
        } catch (Throwable t) {
            KibiSuite.error("[注册] 自动注册异常", t);
        }
    }

    /** 生成仅含字母数字的随机密码（可读、符合 allowedPasswordCharacters，长度可配）。 */
    private static String randomPassword(int len) {
        final String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder(Math.max(6, len));
        for (int i = 0; i < Math.max(6, len); i++) sb.append(chars.charAt(rnd.nextInt(chars.length())));
        return sb.toString();
    }

    private static Object authmeApi() {
        try {
            Class<?> c = Class.forName("fr.xephi.authme.api.v3.AuthMeApi");
            Method m = c.getMethod("getInstance");
            return m.invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 返回 Boolean（isRegistered / isAuthenticated 的 boolean 原语反射结果）。 */
    private static Object callBoolObj(Object target, String method, Class<?>[] types, Object... args) {
        try {
            Method m = findMethod(target.getClass(), method, types);
            if (m == null) return null;
            return m.invoke(target, args);
        } catch (Throwable t) { return null; }
    }

    /** 调用 void 方法：invoke 不抛异常即视为成功。 */
    private static boolean callVoidOk(Object target, String method, Class<?>[] types, Object... args) {
        try {
            Method m = findMethod(target.getClass(), method, types);
            if (m == null) return false;
            m.invoke(target, args);
            return true;
        } catch (Throwable t) { return false; }
    }

    /** 在类及其父类中按参数类型找方法（兼容 Api 实现类继承的情况）。 */
    private static Method findMethod(Class<?> cls, String name, Class<?>[] types) {
        Class<?> cur = cls;
        while (cur != null) {
            try {
                Method m = cur.getDeclaredMethod(name, types);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }
}
