package com.kibicraft.suite.feature;

import com.kibicraft.suite.GeyserBridge;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.geysermc.cumulus.form.ModalForm;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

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
    private ScheduledExecutorService scheduler;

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
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "kibi-suite-tpa");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(this::scan, 3, settings.tpaPollSeconds(), TimeUnit.SECONDS);
    }

    public void reload() { presented.clear(); tracked.clear(); start(); }
    public void stop() {
        if (scheduler != null) { scheduler.shutdownNow(); scheduler = null; }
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
            ModalForm form = ModalForm.builder()
                    .title(settings.theme("{title}" + settings.tpaTitle()))
                    .content(content)
                    .button1(settings.theme("{primary}" + settings.tpaAccept()))
                    .button2(settings.theme("{back}" + settings.tpaDeny()))
                    .validResultHandler(response -> {
                        boolean accept = response.clickedButtonId() == 0;
                        boolean done = false;
                        String method = accept ? "acceptRequest" : "cancelRequest";
                        if (manager != null) {
                            for (Method m : manager.getClass().getMethods()) {
                                if (!m.getName().equals(method)) continue;
                                Class<?>[] ps = m.getParameterTypes();
                                if (ps.length == 1 && ps[0].isInstance(req)) {
                                    try { m.invoke(manager, req); done = true; } catch (Throwable ignored) { }
                                    break;
                                }
                            }
                        }
                        if (!done) {
                            Player p = plugin.getServer().getPlayer(receiver);
                            if (p != null) p.performCommand(accept ? "tpaccept" : "tpadeny");
                        }
                    })
                    .closedOrInvalidResultHandler(() -> { })
                    .build();
            GeyserBridge.sendForm(receiver, form);
        } catch (Throwable ignored) {
            synchronized (tracked) { presented.remove(req); }
        }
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
