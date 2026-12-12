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
 * 原生插件可直接拿到 Bukkit Player；AuthMe API 仍用反射以兼容 fork 差异。
 */
public final class RegisterFeature {
    private final KibiSuite plugin;
    private final Settings settings;
    private final Set<UUID> offered = ConcurrentHashMap.newKeySet();

    public RegisterFeature(KibiSuite plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public void reload() { offered.clear(); }
    public void stop() { }

    public void offer(UUID uuid) {
        if (uuid == null || !GeyserBridge.isBedrock(uuid)) return;
        Player player = plugin.getServer().getPlayer(uuid);
        if (player == null) return;
        Object authme = authmeApi();
        if (authme == null) return;
        if (Boolean.TRUE.equals(call(authme, "isRegistered", new Class<?>[]{String.class}, player.getName()))) {
            return; // 已注册 -> AuthMe bedrockAutoLogin 处理
        }
        if (!offered.add(uuid)) return;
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
                        boolean ok = callBool(authme, "forceRegister", new Class<?>[]{Player.class, String.class}, player, pw);
                        if (!ok) ok = callBool(authme, "registerPlayer", new Class<?>[]{String.class, String.class}, player.getName(), pw);
                        if (!ok) {
                            GeyserBridge.message(uuid, "§c注册失败，请联系管理员。");
                            return;
                        }
                        callBool(authme, "forceLogin", new Class<?>[]{Player.class, boolean.class}, player, true);
                        GeyserBridge.message(uuid, "§a注册成功，已自动登录。欢迎来到心域物语！");
                    })
                    .closedOrInvalidResultHandler(() -> { })
                    .build();
            GeyserBridge.sendForm(uuid, form);
        } catch (Throwable ignored) {
            offered.remove(uuid);
        }
    }

    private static Object authmeApi() {
        try {
            Class<?> c = Class.forName("fr.xephi.authme.api.v3.AuthMeApi");
            Method m = c.getMethod("getInstance");
            return m.invoke(null);
        } catch (Throwable ignored) { return null; }
    }

    private static Object call(Object target, String method, Class<?>[] types, Object... args) {
        try {
            Method m = target.getClass().getMethod(method, types);
            return m.invoke(target, args);
        } catch (Throwable ignored) { return null; }
    }

    private static boolean callBool(Object target, String method, Class<?>[] types, Object... args) {
        try {
            Method m = target.getClass().getMethod(method, types);
            m.invoke(target, args);
            return true;
        } catch (Throwable ignored) { return false; }
    }
}
