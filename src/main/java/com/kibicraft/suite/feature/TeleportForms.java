package com.kibicraft.suite.feature;

import com.kibicraft.suite.CumulusForms;
import com.kibicraft.suite.DominionBridge;
import com.kibicraft.suite.GeyserBridge;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * 基岩版传送类 CustomForm：全服在线玩家下拉列表（TPA）、可传送领地下拉列表。
 * 两个表单都带「返回上一级」：下拉第一项 + 右上角 X 均回到来源分类菜单。
 * 全部命令在主线程回调里执行（CumulusForms 已保证回调切回主线程）。
 */
public final class TeleportForms {
    private final Settings settings;

    public TeleportForms(Settings settings) { this.settings = settings; }

    /** 下拉第一项的「返回上一级」文案。 */
    private String backOption() {
        return settings.theme(settings.raw("teleport-forms.back-option", "{back}← 返回上一级"));
    }

    /** 统一构造：label 提示 + dropdown（第一项为返回上一级）；返回项与关闭都走 onBack。 */
    private void showListForm(Player p, String cfgKey, String defTitle, String defContent,
                              List<String> entries, Consumer<String> onPick, Runnable onBack) {
        String title = settings.theme(settings.raw("teleport-forms." + cfgKey + ".title", defTitle));
        String content = settings.theme(settings.raw("teleport-forms." + cfgKey + ".content", defContent));
        String ddLabel = settings.theme(settings.raw("teleport-forms." + cfgKey + ".dropdown-label", "{text}选择目标"));

        List<String> options = new ArrayList<>();
        options.add(backOption());
        options.addAll(entries);

        List<CumulusForms.Field> fields = new ArrayList<>();
        fields.add(CumulusForms.Field.label(content));
        fields.add(CumulusForms.Field.dropdown(ddLabel, options));
        Object form = CumulusForms.custom(title, fields, values -> {
            if (values == null || values.length < 2) return;
            int idx = (Integer) values[1];
            if (idx <= 0) { onBack.run(); return; }   // 返回上一级
            if (idx >= options.size()) return;
            onPick.accept(options.get(idx));
        }, onBack);
        GeyserBridge.sendForm(p.getUniqueId(), form);
    }

    /** TPA：下拉列出全服在线玩家（不含自己）→ /tpa <name>。 */
    public void openTpa(Player p, Runnable onBack) {
        List<String> names = new ArrayList<>();
        try {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (online.getUniqueId().equals(p.getUniqueId())) continue;
                String n = online.getName();
                if (n != null && !n.isBlank()) names.add(n);
            }
        } catch (Throwable t) {
            KibiSuite.error("[传送] 读取在线玩家失败", t);
        }
        names.sort(Comparator.comparing(String::toLowerCase));
        if (names.isEmpty()) {
            p.sendMessage("§e当前没有其他在线玩家可传送。");
            return;
        }
        showListForm(p, "tpa", "{title}传送至玩家", "{text}选择要传送到的玩家：",
                names, name -> p.performCommand("tpa " + name), onBack);
    }

    /** 领地传送：下拉只列「有传送权限 / 领地允许传送 / 已设置传送点」的领地 → /dominion tp <name>。 */
    public void openDominionAll(Player p, Runnable onBack) {
        List<String> names = DominionBridge.listTeleportable(p);
        if (names.isEmpty()) {
            p.sendMessage("§e当前没有可传送的领地（需已设传送点，且你有传送权限或领地允许传送）。");
            return;
        }
        showListForm(p, "dominion-all", "{title}传送至领地", "{text}以下是你可传送的领地：",
                names, display -> {
                    String pure = DominionBridge.pureName(display);
                    if (!pure.isEmpty()) p.performCommand("dominion tp " + pure);
                }, onBack);
    }

    /** 我的领地：下拉只列玩家自己拥有的领地（沿用 Dominion 自己的权限语义）。 */
    public void openDominionMine(Player p, Runnable onBack) {
        List<String> mine = DominionBridge.listNames(p.getUniqueId());
        if (mine.isEmpty()) {
            p.sendMessage("§e你还没有领地。");
            return;
        }
        showListForm(p, "dominion-mine", "{title}我的领地", "{text}选择你的领地：",
                mine, display -> {
                    String pure = DominionBridge.pureName(display);
                    if (!pure.isEmpty()) p.performCommand("dominion tp " + pure);
                }, onBack);
    }
}
