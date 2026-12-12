package com.kibicraft.suite;

import org.geysermc.api.GeyserApiBase;
import org.geysermc.geyser.api.GeyserApi;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Geyser 官方 API 桥接（原生插件直接引用，无需反射）。
 *
 * ★ 26.12.13 修复：sendForm 的第二参数是 Cumulus Form。Geyser-Spigot 与 floodgate-spigot
 * 都内嵌了 Cumulus，静态 import 会让 kibi-core 解析到 Floodgate 那份 Form，
 * 触发 LinkageError（loader constraint violation），基岩表单全部不弹。
 * 现在表单对象由 {@link CumulusForms} 从 Geyser 的类加载器构造，
 * 本类再通过反射定位「参数类型确实匹配该对象」的 sendForm 方法，彻底绕开静态签名。
 */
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

    /** form 必须由 CumulusForms 构造（即来自 Geyser 的类加载器）。 */
    public static boolean sendForm(UUID uuid, Object form) {
        try {
            GeyserApiBase a = api();
            if (a == null || form == null) {
                org.bukkit.Bukkit.getLogger().warning("[kibi-core][表单] GeyserApi 或 form 为空，无法发送");
                return false;
            }
            boolean bedrock = a.isBedrockPlayer(uuid);
            KibiSuite.debug("sendForm 目标 UUID=" + uuid + " bedrock=" + bedrock
                    + " formClass=" + form.getClass().getName() + " formLoader=" + form.getClass().getClassLoader());
            Method target = null;
            for (Method m : a.getClass().getMethods()) {
                if (!m.getName().equals("sendForm") || m.getParameterCount() != 2) continue;
                Class<?>[] ps = m.getParameterTypes();
                if (!ps[0].isInstance(uuid) || !ps[1].isInstance(form)) continue;
                target = m;
                break;
            }
            if (target == null) {
                org.bukkit.Bukkit.getLogger().warning("[kibi-core][表单] 未找到匹配的 sendForm：form=" + form.getClass().getName());
                return false;
            }
            KibiSuite.debug("sendForm 命中方法: " + target + "（声明类 " + target.getDeclaringClass().getName() + "）");
            boolean ok = Boolean.TRUE.equals(target.invoke(a, uuid, form));
            org.bukkit.Bukkit.getLogger().info("[kibi-core][表单] sendForm(" + uuid + ") bedrock=" + bedrock
                    + " result=" + ok + " formLoader=" + form.getClass().getClassLoader());
            return ok;
        } catch (Throwable t) {
            org.bukkit.Bukkit.getLogger().warning("[kibi-core][表单] sendForm 异常: " + t);
            return false;
        }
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
