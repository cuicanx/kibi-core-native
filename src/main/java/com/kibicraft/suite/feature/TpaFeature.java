package com.kibicraft.suite.feature;

import com.kibicraft.suite.CumulusForms;
import com.kibicraft.suite.GeyserBridge;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bedrock-friendly TPA 请求弹窗（对接 JustTPA）。
 *
 * ★ Bug 修复说明（旧 kibi-core 的「二次请求不弹」）：
 *   旧版用 sender|receiver|here 字符串做 key 放进 handled 集合，且永不移除。
 *   对方再次发同样的请求 -> key 相同 -> 被当成已处理跳过 -> 本次进服再也不弹。
 *
 *   新版改为：
 *   - 以【请求对象身份】(IdentityHashMap) 追踪：每个新的请求对象都是新的弹窗机会。
 *   - 当请求从 JustTPA 列表消失（被接受/拒绝/超时）后移除追踪，对方再发会重新弹。
 *   - 加【超时】：超过 request-timeout-seconds 后释放追踪，防止 JustTPA 没清理请求
 *     导致永远不弹的边界情况。
 */
public final class TpaFeature {
    private final KibiSuite plugin;
    private final Settings settings;
    /** 用 Bukkit 主线程调度替代自建后台线程：所有 Bukkit/Geyser API 都在主线程调用，线程安全。 */
    private org.bukkit.scheduler.BukkitTask task;

    /** 请求对象 -> 首次发现时间（毫秒）。用身份而非字符串，允许同玩家的新请求。 */
    private final Map<Object, Long> tracked = new IdentityHashMap<>();
    /** 已弹窗的请求对象（避免同一个对象每轮重复弹）。 */
    private final java.util.Set<Object> presented = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

    public TpaFeature(KibiSuite plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public void start() {
        stop();
        if (!settings.tpaEnabled()) return;
        // poll-seconds → ticks；最小 20 tick（1 秒）。主线程执行，避免异步调用 Bukkit/Geyser API。
        long period = Math.max(20L, settings.tpaPollSeconds() * 20L);
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::scan, 60L, period);
    }

    public void reload() { presented.clear(); tracked.clear(); start(); }
    public void stop() {
        if (task != null) { task.cancel(); task = null; }
    }

    private void scan() {
        if (!settings.tpaEnabled() || !GeyserBridge.available()) return;
        try {
            org.bukkit.plugin.Plugin justTpa = Bukkit.getPluginManager().getPlugin("JustTPA");
            if (justTpa == null) return;
            Object manager = field(justTpa, "teleportRequestManager");
            if (manager == null) return;
            Object reqsObj = call(manager, "getRequests");
            if (!(reqsObj instanceof List<?> list)) return;

            long now = System.currentTimeMillis();
            long timeoutMs = settings.tpaTimeoutSeconds() * 1000L;

            // 1) 清理：请求已消失（被处理）或超时 -> 释放追踪，允许下次弹窗
            synchronized (tracked) {
                tracked.keySet().removeIf(req -> !list.contains(req)
                        || (now - tracked.getOrDefault(req, now) > timeoutMs));
                presented.removeIf(req -> !tracked.containsKey(req));
            }

            // 2) 新请求 -> 弹窗
            for (Object req : list) {
                try {
                    Object r = call(req, "getReceiver");
                    if (!(r instanceof UUID receiver) || !GeyserBridge.isBedrock(receiver)) continue;
                    synchronized (tracked) {
                        tracked.putIfAbsent(req, now);
                        if (presented.contains(req)) continue; // 同一对象只弹一次
                        presented.add(req);
                    }
                    Object s = call(req, "getSender");
                    UUID sender = s instanceof UUID u ? u : null;
                    boolean here = Boolean.TRUE.equals(call(req, "isHereRequest"));
                    String senderName = resolveName(sender);
                    present(manager, req, receiver, senderName, here);
                } catch (Throwable ignored) {
                    // 单个请求异常不影响其它
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void present(Object manager, Object req, UUID receiver, String senderName, boolean here) {
        String verb = settings.theme(here ? settings.tpaVerbHere() : settings.tpaVerbTo());
        String content = settings.theme(settings.tpaContent())
                .replace("{sender}", senderName)
                .replace("{verb}", verb);
        try {
            Object form = CumulusForms.modal(
                    settings.theme("{title}" + settings.tpaTitle()),
                    content,
                    settings.theme("{primary}" + settings.tpaAccept()),
                    settings.theme("{back}" + settings.tpaDeny()),
                    id -> {
                        boolean accept = id == 0;
                        boolean done = false;
                        if (accept) {
                            done = invokeOneArg(manager, "acceptRequest", req);
                        } else {
                            // JustTPA 的无参 cancelRequest 会把语言键原文发到聊天框
                            // （messages.request.canceled），改用带消息参数的重载。
                            String receiverName = resolveName(receiver);
                            String toSender = settings.theme(settings.tpaDenySenderMessage())
                                    .replace("{sender}", senderName).replace("{receiver}", receiverName);
                            String toReceiver = settings.theme(settings.tpaDenyReceiverMessage())
                                    .replace("{sender}", senderName).replace("{receiver}", receiverName);
                            done = invokeCancel(manager, req, toSender, toReceiver);
                        }
                        if (!done) {
                            Player p = plugin.getServer().getPlayer(receiver);
                            if (p != null) p.performCommand(accept ? "tpaccept" : "tpadeny");
                        }
                    });
            GeyserBridge.sendForm(receiver, form);
        } catch (Throwable ignored) {
            synchronized (tracked) { presented.remove(req); }
        }
    }

    /** 调用 JustTPA 的单参方法（acceptRequest）。 */
    private static boolean invokeOneArg(Object target, String name, Object arg) {
        if (target == null) return false;
        for (Method m : target.getClass().getMethods()) {
            if (!m.getName().equals(name)) continue;
            Class<?>[] ps = m.getParameterTypes();
            if (ps.length == 1 && ps[0].isInstance(arg)) {
                try { m.invoke(target, arg); return true; } catch (Throwable ignored) { }
            }
        }
        return false;
    }

    /** 调用 JustTPA 的 cancelRequest(request, senderMessage, receiverMessage)。 */
    private static boolean invokeCancel(Object manager, Object req, String toSender, String toReceiver) {
        if (manager == null) return false;
        for (Method m : manager.getClass().getMethods()) {
            if (!m.getName().equals("cancelRequest")) continue;
            Class<?>[] ps = m.getParameterTypes();
            if (ps.length != 3 || !ps[0].isInstance(req)
                    || !ps[1].isInstance(toSender) || !ps[2].isInstance(toReceiver)) continue;
            try {
                m.invoke(manager, req, toSender, toReceiver);
                return true;
            } catch (Throwable ignored) { }
        }
        return false;
    }

    private static String resolveName(UUID uuid) {
        if (uuid == null) return "某玩家";
        Player p = Bukkit.getPlayer(uuid);
        if (p != null) return p.getName();
        try {
            org.bukkit.OfflinePlayer op = Bukkit.getOfflinePlayer(uuid);
            if (op.getName() != null && !op.getName().isEmpty()) return op.getName();
        } catch (Throwable ignored) { }
        return "某玩家";
    }

    // ---------- 反射小工具（JustTPA 无公开 API）----------
    private static Object field(Object target, String name) {
        if (target == null) return null;
        try {
            Field f = target.getClass().getField(name);
            f.setAccessible(true);
            return f.get(target);
        } catch (Throwable ignored) { return null; }
    }

    private static Object call(Object target, String method) {
        if (target == null) return null;
        try {
            Method m = target.getClass().getMethod(method);
            m.setAccessible(true);
            return m.invoke(target);
        } catch (Throwable ignored) { return null; }
    }

    private static Object call(Object target, String method, Class<?>[] types, Object... args) {
        if (target == null) return null;
        try {
            Method m = target.getClass().getMethod(method, types);
            m.setAccessible(true);
            return m.invoke(target, args);
        } catch (Throwable ignored) { return null; }
    }
}
