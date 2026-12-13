package com.kibicraft.suite.feature;

import com.kibicraft.suite.CumulusForms;
import com.kibicraft.suite.DominionBridge;
import com.kibicraft.suite.GeyserBridge;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * 基岩版传送类 CustomForm：TPA 输入玩家名、领地下拉选择。
 * 全部命令在主线程回调里执行（CumulusForms.custom 已保证回调切回主线程）。
 */
public final class TeleportForms {
    private final Settings settings;

    public TeleportForms(Settings settings) { this.settings = settings; }

    /** TPA：输入框填玩家名 + 提交 → /tpa <name>。 */
    public void openTpa(Player p) {
        String title = settings.theme(settings.raw("teleport-forms.tpa.title", "{title}传送至玩家"));
        String label = settings.theme(settings.raw("teleport-forms.tpa.input-label", "{text}输入要传送到的玩家名"));
        String ph = settings.raw("teleport-forms.tpa.placeholder", "玩家名");
        List<CumulusForms.Field> fields = new ArrayList<>();
        fields.add(CumulusForms.Field.label(settings.theme(settings.raw("teleport-forms.tpa.hint", "{text}输入玩家名后提交，将向其发送传送请求"))));
        fields.add(CumulusForms.Field.input(label, ph, ""));
        Object form = CumulusForms.custom(title, fields, values -> {
            if (values == null || values.length < 2) return;
            String name = String.valueOf(values[1]).trim();
            if (name.isEmpty()) { p.sendMessage("§c玩家名不能为空。"); return; }
            p.performCommand("tpa " + name);
        });
        GeyserBridge.sendForm(p.getUniqueId(), form);
    }

    /** 领地传送：下拉框列出全服领地 → /dominion tp <name>。 */
    public void openDominionAll(Player p) {
        List<String> all = DominionBridge.listNames(null);
        showDominion(p, all, "dominion-all",
                "{title}传送至领地", "{text}选择要传送的领地",
                "{text}以下是全服所有可传送领地：");
    }

    /** 我的领地：下拉框只列玩家自己的领地。 */
    public void openDominionMine(Player p) {
        List<String> mine = DominionBridge.listNames(p.getUniqueId());
        showDominion(p, mine, "dominion-mine",
                "{title}我的领地", "{text}选择你的领地",
                "{text}以下是你的领地：");
    }

    private void showDominion(Player p, List<String> names, String cfgKey,
                              String defTitle, String defContent, String defHint) {
        if (names.isEmpty()) {
            p.sendMessage("§e当前没有可传送的领地。");
            return;
        }
        String title = settings.theme(settings.raw("teleport-forms." + cfgKey + ".title", defTitle));
        String content = settings.theme(settings.raw("teleport-forms." + cfgKey + ".content", defContent));
        String hint = settings.theme(settings.raw("teleport-forms." + cfgKey + ".hint", defHint));
        String ddLabel = settings.theme(settings.raw("teleport-forms." + cfgKey + ".dropdown-label", "{text}选择领地"));

        List<CumulusForms.Field> fields = new ArrayList<>();
        fields.add(CumulusForms.Field.label(content + "\n" + hint));
        fields.add(CumulusForms.Field.dropdown(ddLabel, names));
        Object form = CumulusForms.custom(title, fields, values -> {
            if (values == null || values.length < 2) return;
            int idx = (Integer) values[1];
            if (idx < 0 || idx >= names.size()) return;
            String pure = DominionBridge.pureName(names.get(idx));
            if (pure.isEmpty()) return;
            p.performCommand("dominion tp " + pure);
        });
        GeyserBridge.sendForm(p.getUniqueId(), form);
    }
}
