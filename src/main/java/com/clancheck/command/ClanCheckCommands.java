package com.clancheck.command;

import com.clancheck.ClanScanner;
import com.clancheck.LogManager;
import com.clancheck.ScanCache;
import com.clancheck.api.ImgBBApi;
import com.clancheck.config.ClanCheckConfig;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.text.Text;

import java.util.List;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/**
 * Регистрация и обработка консольных команд мода /clancheck.
 */
public final class ClanCheckCommands {

    private ClanCheckCommands() {}

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(
            literal("clancheck")

                // /clancheck start
                .then(literal("start")
                    .executes(ctx -> {
                        ClanScanner.start();
                        return 1;
                    })
                )

                // /clancheck stop
                .then(literal("stop")
                    .executes(ctx -> {
                        ClanScanner.stop();
                        return 1;
                    })
                )

                // /clancheck setprovider <провайдер> [ключ]
                .then(literal("setprovider")
                    .then(argument("provider", StringArgumentType.word())
                        // без ключа (для ollama)
                        .executes(ctx -> {
                            String providerStr = StringArgumentType.getString(ctx, "provider").toLowerCase();
                            AiProvider provider = AiProvider.fromId(providerStr);

                            if (provider == null) {
                                ctx.getSource().sendFeedback(Text.literal(providerErrorMessage(providerStr)));
                                return 0;
                            }

                            if (provider.requiresApiKey()) {
                                ctx.getSource().sendFeedback(Text.literal(
                                    "§eДля §f" + provider.getId() + " §eнужен ключ: §f/clancheck setprovider "
                                            + provider.getId() + " <ключ>"
                                ));
                                return 0;
                            }

                            ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                            cfg.aiProvider = provider.getId();
                            cfg.aiApiKey = "";
                            ClanCheckConfig.save();

                            ctx.getSource().sendFeedback(Text.literal(
                                "§aПровайдер §f" + provider.getDisplayName() + " §aсохранён! Модель: §f" + cfg.ollamaModel +
                                "\n§7Сменить модель: §f/clancheck setmodel <модель>"
                            ));
                            return 1;
                        })
                        // с ключом (для облачных провайдеров)
                        .then(argument("key", StringArgumentType.greedyString())
                            .executes(ctx -> {
                                String providerStr = StringArgumentType.getString(ctx, "provider").toLowerCase();
                                String key = StringArgumentType.getString(ctx, "key").trim();
                                AiProvider provider = AiProvider.fromId(providerStr);

                                if (provider == null) {
                                    ctx.getSource().sendFeedback(Text.literal(providerErrorMessage(providerStr)));
                                    return 0;
                                }

                                ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                                cfg.aiProvider = provider.getId();
                                cfg.aiApiKey = key;
                                ClanCheckConfig.save();

                                ctx.getSource().sendFeedback(Text.literal(
                                    "§aПровайдер §f" + provider.getDisplayName() + " §aсохранён!"
                                ));
                                return 1;
                            })
                        )
                    )
                )

                // /clancheck setmodel <модель>
                .then(literal("setmodel")
                    .then(argument("model", StringArgumentType.greedyString())
                        .executes(ctx -> {
                            String model = StringArgumentType.getString(ctx, "model").trim();
                            ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                            cfg.ollamaModel = model;
                            ClanCheckConfig.save();
                            ctx.getSource().sendFeedback(Text.literal(
                                "§aOllama модель изменена на: §f" + model
                            ));
                            return 1;
                        })
                    )
                )

                // /clancheck setkey imgbb <ключ(и)> — перезаписывает пул ключей
                .then(literal("setkey")
                    .then(literal("imgbb")
                        .then(argument("key", StringArgumentType.greedyString())
                            .executes(ctx -> {
                                String raw = StringArgumentType.getString(ctx, "key").trim();
                                String[] parts = raw.split("[,\\s]+");
                                ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                                cfg.clearImgbbKeys();
                                int count = 0;
                                for (String k : parts) {
                                    if (!k.isBlank()) {
                                        cfg.addImgbbKey(k);
                                        count++;
                                    }
                                }
                                ClanCheckConfig.save();
                                ImgBBApi.resetRotation();
                                ctx.getSource().sendFeedback(Text.literal(
                                    "§aСохранён пул ключей ImgBB (всего: §f" + count + "§a шт.)!"
                                ));
                                return 1;
                            })
                        )
                    )
                )

                // /clancheck addkey imgbb <ключ(и)> — добавляет ключ(и) в существующий пул
                .then(literal("addkey")
                    .then(literal("imgbb")
                        .then(argument("key", StringArgumentType.greedyString())
                            .executes(ctx -> {
                                String raw = StringArgumentType.getString(ctx, "key").trim();
                                String[] parts = raw.split("[,\\s]+");
                                ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                                int added = 0;
                                for (String k : parts) {
                                    if (!k.isBlank()) {
                                        cfg.addImgbbKey(k);
                                        added++;
                                    }
                                }
                                ClanCheckConfig.save();
                                ctx.getSource().sendFeedback(Text.literal(
                                    "§aДобавлено ключей ImgBB: §f" + added + " §7(всего в пуле: §f" + cfg.getImgbbKeys().size() + "§7)"
                                ));
                                return 1;
                            })
                        )
                    )
                )

                // /clancheck keys imgbb [list|clear|reset]
                .then(literal("keys")
                    .then(literal("imgbb")
                        .executes(ctx -> showImgbbKeys(ctx.getSource()))
                        .then(literal("list")
                            .executes(ctx -> showImgbbKeys(ctx.getSource()))
                        )
                        .then(literal("clear")
                            .executes(ctx -> {
                                ClanCheckConfig.getInstance().clearImgbbKeys();
                                ClanCheckConfig.save();
                                ImgBBApi.resetRotation();
                                ctx.getSource().sendFeedback(Text.literal("§aВсе ключи ImgBB удалены из пула."));
                                return 1;
                            })
                        )
                        .then(literal("reset")
                            .executes(ctx -> {
                                ImgBBApi.resetRotation();
                                ctx.getSource().sendFeedback(Text.literal("§aИндекс ротации ключей ImgBB сброшен на первый."));
                                return 1;
                            })
                        )
                    )
                )

                // /clancheck batch <1-64>
                .then(literal("batch")
                    .then(argument("size", IntegerArgumentType.integer(1, 64))
                        .executes(ctx -> {
                            int size = IntegerArgumentType.getInteger(ctx, "size");
                            ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                            cfg.batchSize = size;
                            ClanCheckConfig.save();
                            ctx.getSource().sendFeedback(Text.literal(
                                "§aРазмер пачки для ИИ: §f" + size + " §7(на странице 21 клан)"
                            ));
                            return 1;
                        })
                    )
                )

                // /clancheck debug
                .then(literal("debug")
                    .executes(ctx -> {
                        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                        cfg.debug = !cfg.debug;
                        ClanCheckConfig.save();
                        ctx.getSource().sendFeedback(Text.literal(
                            "§aОтладочные сообщения: " + (cfg.debug ? "§aвключены" : "§cвыключены")
                        ));
                        return 1;
                    })
                )

                // /clancheck cache clear|toggle
                .then(literal("cache")
                    .then(literal("clear")
                        .executes(ctx -> {
                            ScanCache.clear();
                            ctx.getSource().sendFeedback(Text.literal("§aКэш проверок очищен."));
                            return 1;
                        })
                    )
                    .then(literal("toggle")
                        .executes(ctx -> {
                            ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                            cfg.useCache = !cfg.useCache;
                            ClanCheckConfig.save();
                            ctx.getSource().sendFeedback(Text.literal(
                                "§aКэш между сканами: " + (cfg.useCache ? "§aвключен" : "§cвыключен")
                            ));
                            return 1;
                        })
                    )
                )

                // /clancheck status
                .then(literal("status")
                    .executes(ctx -> {
                        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                        boolean isOllama = "ollama".equalsIgnoreCase(cfg.aiProvider);
                        boolean aiOk = isOllama
                                ? !cfg.aiProvider.isBlank()
                                : (cfg.aiApiKey != null && !cfg.aiApiKey.isBlank());
                        List<String> imgbbKeys = cfg.getImgbbKeys();
                        boolean imgbbOk = !imgbbKeys.isEmpty();
                        int activeIdx = ImgBBApi.getActiveKeyIndex(imgbbKeys.size());
                        String imgbbStatus = imgbbOk
                                ? "§a✔ " + imgbbKeys.size() + " шт. §7(активен: §f#" + (activeIdx + 1) + " " + ImgBBApi.maskKey(imgbbKeys.get(activeIdx)) + "§7)"
                                : "§c✘ не задан";
                        String provStr = (cfg.aiProvider != null && !cfg.aiProvider.isBlank())
                                ? cfg.aiProvider : "§cне задан";
                        String modelStr = isOllama ? " §7(модель: §f" + cfg.ollamaModel + "§7)" : "";

                        ctx.getSource().sendFeedback(Text.literal(
                            "§e=== ClanCheck статус ===\n" +
                            "§7Провайдер: §f" + provStr + modelStr + "\n" +
                            "§7AI ключ:   " + (isOllama ? "§a✔ локально" : (aiOk ? "§a✔ задан" : "§c✘ не задан")) + "\n" +
                            "§7ImgBB:     " + imgbbStatus + "\n" +
                            "§7Пачка ИИ:  §f" + cfg.batchSize + " кланов\n" +
                            "§7Кэш:       " + (cfg.useCache ? "§aвключен §7(" + ScanCache.size() + " записей)" : "§cвыключен") + "\n" +
                            "§7Скан:      " + (ClanScanner.isRunning() ? "§aактивен" : "§cостановлен") + "\n" +
                            "§7Логи: §f" + LogManager.getLogDir().toAbsolutePath()
                        ));
                        return 1;
                    })
                )

                // /clancheck gui
                .then(literal("gui")
                    .executes(ctx -> {
                        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                        cfg.guiOpen = !cfg.guiOpen;
                        ClanCheckConfig.save();
                        ctx.getSource().sendFeedback(Text.literal(
                            "§aОкно настроек ClanCheck: " + (cfg.guiOpen ? "§aвключено §7(отображается в меню списка кланов)" : "§cскрыто")
                        ));
                        return 1;
                    })
                )

                // /clancheck help (по умолчанию)
                .executes(ctx -> {
                    ctx.getSource().sendFeedback(Text.literal(
                        "§e=== ClanCheck команды ===\n" +
                        "§f/clancheck gui §7— открыть/скрыть GUI настроек (в списке кланов: RSHIFT или кнопка ⚙)\n" +
                        "§f/clancheck start §7— запустить скан (или клавиша §fK§7)\n" +
                        "§f/clancheck stop §7— остановить сканирование\n" +
                        "§f/clancheck setprovider <провайдер> [ключ]\n" +
                        "§7  Провайдеры: " + AiProvider.getAvailableProvidersString() + "\n" +
                        "§f/clancheck setmodel <модель> §7— модель Ollama (по умолч. qwen2.5:7b)\n" +
                        "§f/clancheck addkey imgbb <ключ> §7— добавить ключ в пул ImgBB\n" +
                        "§f/clancheck setkey imgbb <ключ(и)> §7— перезаписать пул ключей ImgBB\n" +
                        "§f/clancheck keys imgbb [list|clear|reset] §7— управление пулом ImgBB\n" +
                        "§f/clancheck batch <1-64> §7— размер пачки для ИИ (по умолч. 21)\n" +
                        "§f/clancheck debug §7— отладочные сообщения вкл/выкл\n" +
                        "§f/clancheck cache clear|toggle §7— кэш проверок между сканами\n" +
                        "§f/clancheck status §7— статус мода"
                    ));
                    return 1;
                })
        );
    }

    private static int showImgbbKeys(FabricClientCommandSource source) {
        List<String> keys = ClanCheckConfig.getInstance().getImgbbKeys();
        if (keys.isEmpty()) {
            source.sendFeedback(Text.literal("§eПул ключей ImgBB пуст. Добавьте ключ: §f/clancheck addkey imgbb <ключ>"));
            return 1;
        }
        int activeIdx = ImgBBApi.getActiveKeyIndex(keys.size());
        StringBuilder sb = new StringBuilder("§e=== Пул ключей ImgBB (" + keys.size() + " шт.) ===\n");
        for (int i = 0; i < keys.size(); i++) {
            boolean active = (i == activeIdx);
            sb.append(active ? " §a► " : "   ")
              .append("§7#").append(i + 1).append(": §f").append(ImgBBApi.maskKey(keys.get(i)))
              .append(active ? " §a(активен)" : "")
              .append("\n");
        }
        sb.append("§7Добавить ещё: §f/clancheck addkey imgbb <ключ>\n");
        sb.append("§7Сбросить ротацию: §f/clancheck keys imgbb reset\n");
        sb.append("§7Очистить: §f/clancheck keys imgbb clear");
        source.sendFeedback(Text.literal(sb.toString().trim()));
        return 1;
    }

    private static String providerErrorMessage(String input) {
        return "§cНеизвестный провайдер: §f" + input +
               "\n§7Доступны: " + AiProvider.getAvailableProvidersString();
    }
}
