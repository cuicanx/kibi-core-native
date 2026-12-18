package com.kibicraft.suite;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Cumulus 表单的反射构造器。
 *
 * <p>背景：Geyser-Spigot 与 floodgate-spigot 都内嵌了 org.geysermc.cumulus.form.Form，
 * 但两份 Class 对象不同。kibi-core 若直接 import Cumulus 类型，Bukkit 的插件类加载器
 * 会按全局顺序把它解析到 Floodgate 那份；调用 GeyserApiBase#sendForm(UUID, Form) 时
 * JVM 校验签名发现 Form 的 Class 对象不一致，抛 LinkageError（loader constraint violation），
 * 表现为基岩端 TPA / 菜单 / 欢迎表单全部不弹。</p>
 *
 * <p>本类不持有任何 Cumulus 静态类型，所有表单类和 builder 方法都从 Geyser 的类加载器
 * 显式加载，因此构造出来的 Form 与 GeyserApiBase#sendForm 签名中的 Form 是同一个 Class。</p>
 */
public final class CumulusForms {
    private CumulusForms() {}

    private static ClassLoader geyserLoader() {
        Plugin geyser = Bukkit.getPluginManager().getPlugin("Geyser-Spigot");
        if (geyser != null) return geyser.getClass().getClassLoader();
        return CumulusForms.class.getClassLoader();
    }

    private static Class<?> cumulus(String name) throws ClassNotFoundException {
        return Class.forName("org.geysermc.cumulus." + name, true, geyserLoader());
    }

    /** 构造 SimpleForm（按钮点击回调参数是按钮下标）。返回 null 表示构造失败。 */
    public static Object simple(String title, String content, List<String> buttons, IntConsumer onClick) {
        return simple(title, content, buttons, null, onClick);
    }

    /**
     * 带图标的 SimpleForm。icons 与 buttons 下标一一对应；单项可为 null / 空串（无图标），
     * 或写成 {@code PATH:textures/items/compass} / {@code URL:https://...}。
     */
    public static Object simple(String title, String content, List<String> buttons,
                                List<String> icons, IntConsumer onClick) {
        try {
            Class<?> simple = cumulus("form.SimpleForm");
            KibiSuite.debug("构造 SimpleForm，Geyser loader=" + geyserLoader()
                    + "，Form loader=" + simple.getClassLoader() + "，按钮数=" + (buttons == null ? 0 : buttons.size()));
            Object builder = simple.getMethod("builder").invoke(null);
            call(builder, "title", String.class, title);
            call(builder, "content", String.class, content);
            if (buttons != null) {
                for (int i = 0; i < buttons.size(); i++) {
                    String icon = icons == null || i >= icons.size() ? null : icons.get(i);
                    addButton(builder, buttons.get(i), icon);
                }
            }
            attach(builder, onClick);
            Object form = call(builder, "build");
            KibiSuite.debug("SimpleForm 构造完成: " + form.getClass().getName() + " loader=" + form.getClass().getClassLoader());
            return form;
        } catch (Throwable t) {
            KibiSuite.error("[表单] 构造 SimpleForm 失败", t);
            return null;
        }
    }

    /** 构造 ModalForm（0=button1，1=button2）。 */
    public static Object modal(String title, String content, String button1, String button2, IntConsumer onClick) {
        try {
            Class<?> modal = cumulus("form.ModalForm");
            KibiSuite.debug("构造 ModalForm，Geyser loader=" + geyserLoader()
                    + "，Form loader=" + modal.getClassLoader());
            Object builder = modal.getMethod("builder").invoke(null);
            call(builder, "title", String.class, title);
            call(builder, "content", String.class, content);
            call(builder, "button1", String.class, button1);
            call(builder, "button2", String.class, button2);
            attach(builder, onClick);
            Object form = call(builder, "build");
            KibiSuite.debug("ModalForm 构造完成: " + form.getClass().getName() + " loader=" + form.getClass().getClassLoader());
            return form;
        } catch (Throwable t) {
            KibiSuite.error("[表单] 构造 ModalForm 失败", t);
            return null;
        }
    }

    /** 给按钮加图标；图标串格式 PATH:资源包路径 或 URL:图片地址。 */
    private static void addButton(Object builder, String label, String icon) throws Exception {
        if (icon == null || icon.isBlank()) {
            call(builder, "button", String.class, label);
            return;
        }
        String type = "PATH";
        String data = icon;
        int colon = icon.indexOf(':');
        if (colon > 0) {
            String head = icon.substring(0, colon).toUpperCase();
            if (head.equals("PATH") || head.equals("URL")) {
                type = head;
                data = icon.substring(colon + 1);
            }
        }
        if (data.isBlank()) {
            call(builder, "button", String.class, label);
            return;
        }
        Class<?> enumType = cumulus("util.FormImage$Type");
        Object enumValue = enumType.getMethod("valueOf", String.class).invoke(null, type);
        call(builder, "button", String.class, enumType, String.class, label, enumValue, data);
        KibiSuite.debug("按钮图标: " + label + " -> " + type + ":" + data);
    }

    /**
     * 挂上结果处理器。这里只用 JDK 的 Consumer/Runnable 接口，不出现任何 Cumulus 类型，
     * 因此回调对象不会因为类加载器差异被拒绝。
     */
    private static void attach(Object builder, IntConsumer onClick) throws Exception {
        Consumer<Object> handler = response -> {
            int id = -1;
            try {
                Object r = response;
                id = (Integer) r.getClass().getMethod("clickedButtonId").invoke(r);
            } catch (Throwable t) {
                KibiSuite.warn("[表单] 读取按钮结果失败: " + t);
            }
            try {
                if (onClick == null) return;
                final int buttonId = id;
                // Geyser 的按钮回调运行在 NetherNet 异步线程；Bukkit 禁止异步分发命令/操作玩家，
                // 统一切回主线程执行，避免 "Asynchronous Command Dispatched Async"。
                if (org.bukkit.Bukkit.isPrimaryThread()) {
                    onClick.accept(buttonId);
                } else {
                    org.bukkit.Bukkit.getScheduler().runTask(org.bukkit.plugin.java.JavaPlugin.getPlugin(KibiSuite.class), () -> {
                        try { onClick.accept(buttonId); }
                        catch (Throwable t2) { KibiSuite.warn("[表单] 按钮回调异常: " + t2); }
                    });
                }
            } catch (Throwable t) {
                KibiSuite.warn("[表单] 按钮回调异常: " + t);
            }
        };
        call(builder, "validResultHandler", Consumer.class, handler);
        call(builder, "closedOrInvalidResultHandler", Runnable.class, (Runnable) () -> { });
    }

    private static Object call(Object target, String name, Class<?> param, Object arg) throws Exception {
        Method m = target.getClass().getMethod(name, param);
        return m.invoke(target, arg);
    }

    private static Object call(Object target, String name, Class<?> p1, Class<?> p2,
                               Object a1, Object a2) throws Exception {
        Method m = target.getClass().getMethod(name, p1, p2);
        return m.invoke(target, a1, a2);
    }

    private static Object call(Object target, String name, Class<?> p1, Class<?> p2, Class<?> p3,
                               Object a1, Object a2, Object a3) throws Exception {
        Method m = target.getClass().getMethod(name, p1, p2, p3);
        return m.invoke(target, a1, a2, a3);
    }

    private static Object call(Object target, String name) throws Exception {
        Method m = target.getClass().getMethod(name);
        return m.invoke(target);
    }

    // ==================== CustomForm（输入框 / 下拉框） ====================

    /** 自定义表单组件描述：type=input/dropdown/label，label/placeholder/default/options。 */
    public static final class Field {
        public final String type;
        public final String label;
        public final String placeholder;
        public final String def;
        public final java.util.List<String> options;
        public Field(String type, String label, String placeholder, String def, java.util.List<String> options) {
            this.type = type; this.label = label; this.placeholder = placeholder;
            this.def = def; this.options = options;
        }
        public static Field input(String label, String placeholder, String def) {
            return new Field("input", label, placeholder, def, null);
        }
        public static Field dropdown(String label, java.util.List<String> options) {
            return new Field("dropdown", label, null, null, options);
        }
        public static Field label(String text) {
            return new Field("label", text, null, null, null);
        }
    }

    /**
     * 构造 CustomForm。回调 values[i]：input→字符串，dropdown→选中下标(int)，label→null。
     * 提交取消时回调 null。
     */
    public static Object custom(String title, java.util.List<Field> fields, java.util.function.Consumer<Object[]> onSubmit) {
        return custom(title, fields, onSubmit, null);
    }

    /**
     * 带「关闭/取消」回调的 CustomForm。玩家点右上角 X 时触发 onClose（同样切回主线程）。
     */
    public static Object custom(String title, java.util.List<Field> fields,
                                java.util.function.Consumer<Object[]> onSubmit, Runnable onClose) {
        try {
            Class<?> custom = cumulus("form.CustomForm");
            Object builder = custom.getMethod("builder").invoke(null);
            call(builder, "title", String.class, title);
            for (Field f : fields) {
                switch (f.type) {
                    case "input" -> call(builder, "input", String.class, String.class, String.class,
                            f.label, f.placeholder == null ? "" : f.placeholder, f.def == null ? "" : f.def);
                    case "dropdown" -> call(builder, "dropdown", String.class, java.util.List.class,
                            f.label, f.options == null ? java.util.List.of() : f.options);
                    case "label" -> call(builder, "label", String.class, f.label);
                    default -> { }
                }
            }
            // 挂响应：CustomFormResponse 用 asInput(i)/asDropdown(i) 取值
            Consumer<Object> handler = response -> {
                try {
                    Object[] values = new Object[fields.size()];
                    for (int i = 0; i < fields.size(); i++) {
                        Field f = fields.get(i);
                        if (f.type.equals("input")) {
                            values[i] = response.getClass().getMethod("asInput", int.class).invoke(response, i);
                        } else if (f.type.equals("dropdown")) {
                            values[i] = response.getClass().getMethod("asDropdown", int.class).invoke(response, i);
                        }
                    }
                    final Object[] v = values;
                    if (Bukkit.isPrimaryThread()) {
                        if (onSubmit != null) onSubmit.accept(v);
                    } else {
                        Bukkit.getScheduler().runTask(org.bukkit.plugin.java.JavaPlugin.getPlugin(KibiSuite.class), () -> {
                            try { if (onSubmit != null) onSubmit.accept(v); }
                            catch (Throwable t) { KibiSuite.warn("[表单] CustomForm 回调异常: " + t); }
                        });
                    }
                } catch (Throwable t) {
                    KibiSuite.warn("[表单] CustomForm 响应解析失败: " + t);
                }
            };
            call(builder, "validResultHandler", Consumer.class, handler);
            Runnable closeHandler = () -> {
                if (onClose == null) return;
                if (Bukkit.isPrimaryThread()) {
                    onClose.run();
                } else {
                    Bukkit.getScheduler().runTask(org.bukkit.plugin.java.JavaPlugin.getPlugin(KibiSuite.class), () -> {
                        try { onClose.run(); }
                        catch (Throwable t) { KibiSuite.warn("[表单] CustomForm 关闭回调异常: " + t); }
                    });
                }
            };
            call(builder, "closedOrInvalidResultHandler", Runnable.class, closeHandler);
            Object form = call(builder, "build");
            KibiSuite.debug("CustomForm 构造完成: " + form.getClass().getName());
            return form;
        } catch (Throwable t) {
            KibiSuite.error("[表单] 构造 CustomForm 失败", t);
            return null;
        }
    }
}
