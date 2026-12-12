package com.kibicraft.suite.feature;

import com.kibicraft.suite.GeyserBridge;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;
import org.bukkit.entity.Player;
import org.geysermc.cumulus.form.CustomForm;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 基岩首次注册表单，对接服务器现有 AuthMe（AuthMeReReloaded）。
 *
 * 基岩玩家不走 AuthMe 的 /register（那需要 captcha 验证码，基岩无 GUI 输入），
 * 而是弹 Cumulus CustomForm，提交后调用 AuthMeApi.forceRegister（API 注册路径，
 * 天然绕过 captcha）+ forceLogin，所以基岩玩家完全不需要验证码。
 * Java 玩家的 captcha 配置保持不变。
 */
public final class RegisterFeature {
    private final KibiSuite plugin;
    private final Settings settings;
    private final Set<UUID> offered = ConcurrentHashMap.newKeySet();

    /** floodgate 基岩玩家的 UUID 前缀（实测 .HaooXuan = 00000000-0000-0000-0009-...） */
    private static final String FLOODGATE_PREFIX = "00000000-0000-0000-0009-";

    public RegisterFeature(KibiSuite plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public void reload() { offered.clear(); }
    public void stop() { }

    /** 判定基岩：UUID 前缀优先（最可靠），Geyser API 辅助。 */
    private boolean isBedrock(UUID uuid) {
        if (uuid == null) return false;
        if (uuid.toString().startsWith(FLOODGATE_PREFIX)) return true;
        return GeyserBridge.isBedrock(uuid);
    }

    public void offer(UUID uuid) {
        if (uuid == null) return;
        if (!isBedrock(uuid)) {
            plugin.getLogger().info("[注册] " + uuid + " 非基岩，跳过");
            return;
        }
        Player player = plugin.getServer().getPlayer(uuid);
        if (player == null) {
            plugin.getLogger().warning("[注册] " + uuid + " 玩家不在线，跳过");
            return;
        }
        Object authme = authmeApi();
        if (authme == null) {
            plugin.getLogger().warning("[注册] AuthMeApi 未找到，跳过");
            return;
        }
        Object registered = call(authme, "isRegistered", new Class<?>[]{String.class}, player.getName());
        if (Boolean.TRUE.equals(registered)) {
            plugin.getLogger().info("[注册] " + player.getName() + " 已注册，跳过（走 AuthMe 自动登录）");
            return;
        }
        if (!offered.add(uuid)) return;
        plugin.getLogger().info("[注册] 向基岩玩家 " + player.getName() + " 弹出注册表单");
        present(uuid, player, authme);
    }

    private void present(UUID uuid, Player player, Object authme) {
        int min = settings.registerMinLen();
        try {
            CustomForm form = CustomForm.builder()
                    .title(settings.theme("{title}" + settings.registerTitle()))
                    .label(settings.theme(settings.registerLabel()).replace("{min}", String.valueOf(min)))
                    .input(settings.theme("{accent}" + settings.registerPw()), settings.registerPwPh(), "")
                    .input(settings.theme("{accent}" + settings.registerConfirm()), settings.registerConfirmPh(), "")
                    .validResultHandler(response -> {
                        String pw = response.getInput(0);
                        String confirm = response.getInput(1);
                        if (pw == null || pw.length() < min) {
                            GeyserBridge.message(uuid, "§c密码太短，请至少 " + min + " 位。重新进服可再次注册。");
                            return;
                        }
                        if (!pw.equals(confirm)) {
                            GeyserBridge.message(uuid, "§c两次密码不一致。重新进服可再次注册。");
                            return;
                        }
                        // API_REGISTRATION 路径，绕过 captcha
                        boolean ok = callVoidOk(authme, "forceRegister",
                                new Class<?>[]{Player.class, String.class}, player, pw);
                        if (!ok) {
                            ok = callBool(authme, "registerPlayer",
                                    new Class<?>[]{String.class, String.class}, player.getName(), pw);
                        }
                        plugin.getLogger().info("[注册] " + player.getName() + " forceRegister 结果=" + ok);
                        if (!ok) {
                            GeyserBridge.message(uuid, "§c注册失败，请联系管理员。");
                            return;
                        }
                        callVoidOk(authme, "forceLogin",
                                new Class<?>[]{Player.class, boolean.class}, player, true);
                        offered.remove(uuid);
                        GeyserBridge.message(uuid, "§a注册成功，已自动登录。欢迎来到心域物语！");
                    })
                    .closedOrInvalidResultHandler(() -> offered.remove(uuid))  // 关掉后下次进服可重弹
                    .build();
            boolean sent = GeyserBridge.sendForm(uuid, form);
            plugin.getLogger().info("[注册] sendForm(" + player.getName() + ")=" + sent);
            if (!sent) offered.remove(uuid);
        } catch (Throwable t) {
            plugin.getLogger().warning("[注册] 弹表单异常: " + t);
            offered.remove(uuid);
        }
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

    private static Object call(Object target, String method, Class<?>[] types, Object... args) {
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

    private static boolean callBool(Object target, String method, Class<?>[] types, Object... args) {
        try {
            Method m = findMethod(target.getClass(), method, types);
            if (m == null) return false;
            Object r = m.invoke(target, args);
            return !Boolean.FALSE.equals(r);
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
