package com.kibicraft.suite.feature;

import com.kibicraft.suite.CumulusForms;
import com.kibicraft.suite.GeyserBridge;
import com.kibicraft.suite.KibiSuite;
import com.kibicraft.suite.config.Settings;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 首次进服欢迎表单（一次性，主题配色来自 config.yml）。 */
public final class WelcomeFeature {
    private final KibiSuite plugin;
    private final Settings settings;
    private final Set<UUID> shown = ConcurrentHashMap.newKeySet();
    private Path store;

    public WelcomeFeature(KibiSuite plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        load();
    }

    private void load() {
        try {
            store = plugin.getDataFolder().toPath().resolve("welcome-seen.txt");
            if (Files.exists(store)) {
                for (String line : Files.readAllLines(store, StandardCharsets.UTF_8)) {
                    String s = line.trim();
                    if (s.isEmpty()) continue;
                    try { shown.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) { }
                }
            }
        } catch (Throwable t) { store = null; }
    }

    public void reload() { shown.clear(); load(); }

    public void stop() { }

    public void show(UUID uuid) {
        if (uuid == null || !GeyserBridge.available()) return;
        if (!shown.add(uuid)) return;
        remember(uuid);

        StringBuilder content = new StringBuilder();
        List<String> lines = settings.welcomeContent();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) content.append("\n");
            content.append(settings.theme(lines.get(i)));
        }

        String qq = settings.theme("{accent}") + settings.raw("basic.qq-group", "683070626");
        try {
            Object form = CumulusForms.simple(
                    settings.theme("{title}心域物语 §r§8· 欢迎"),
                    content.toString(),
                    Arrays.asList(
                            settings.theme("{primary}" + settings.welcomeJoin()),
                            settings.theme("{primary}" + settings.welcomeWeb()),
                            settings.theme("{secondary}" + settings.welcomeOk())),
                    id -> {
                        switch (id) {
                            case 0 -> GeyserBridge.message(uuid, qq);
                            case 1 -> GeyserBridge.message(uuid, settings.theme("{accent}") + settings.raw("basic.website", "https://kibi.42web.io/"));
                            default -> { }
                        }
                    });
            GeyserBridge.sendForm(uuid, form);
        } catch (Throwable ignored) {
            shown.remove(uuid);
        }
    }

    private void remember(UUID uuid) {
        if (store == null) return;
        try {
            Files.writeString(store, uuid + System.lineSeparator(), StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (Throwable ignored) { }
    }
}
