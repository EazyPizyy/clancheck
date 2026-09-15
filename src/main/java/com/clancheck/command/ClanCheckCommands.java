package com.clancheck.command;

import com.clancheck.ClanScanner;
import com.clancheck.LogManager;
import com.clancheck.ScanCache;
import com.clancheck.config.ClanCheckConfig;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.text.Text;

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

                // /clancheck setkey imgbb <ключ>
                .then(literal("setkey")
                    .then(literal("imgbb")
                        .then(argument("key", StringArgumentType.greedyString())
                            .executes(ctx -> {
                                String key = StringArgumentType.getString(ctx, "key").trim();
                                ClanCheckConfig.getInstance().imgbbApiKey = key;
                                ClanCheckConfig.save();
                                ctx.getSource().sendFeedback(Text.literal("§aImgBB API ключ сохранён!"));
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
                        boolean imgbbOk = cfg.imgbbApiKey != null && !cfg.imgbbApiKey.isBlank();
                        String provStr = (cfg.aiProvider != null && !cfg.aiProvider.isBlank())
                                ? cfg.aiProvider : "§cне задан";
                        String modelStr = isOllama ? " §7(модель: §f" + cfg.ollamaModel + "§7)" : "";

                        ctx.getSource().sendFeedback(Text.literal(
                            "§e=== ClanCheck статус ===\n" +
                            "§7Провайдер: §f" + provStr + modelStr + "\n" +
                            "§7AI ключ:   " + (isOllama ? "§a✔ локально" : (aiOk ? "§a✔ задан" : "§c✘ не задан")) + "\n" +
                            "§7ImgBB:     " + (imgbbOk ? "§a✔ задан" : "§c✘ не задан") + "\n" +
                            "§7Пачка ИИ:  §f" + cfg.batchSize + " кланов\n" +
                            "§7Кэш:       " + (cfg.useCache ? "§aвключен §7(" + ScanCache.size() + " записей)" : "§cвыключен") + "\n" +
                            "§7Скан:      " + (ClanScanner.isRunning() ? "§aактивен" : "§cостановлен") + "\n" +
                            "§7Логи: §f" + LogManager.getLogDir().toAbsolutePath()
                        ));
                        return 1;
                    })
                )

                // /clancheck help (по умолчанию)
                .executes(ctx -> {
                    ctx.getSource().sendFeedback(Text.literal(
                        "§e=== ClanCheck команды ===\n" +
                        "§f/clancheck start §7— запустить скан (или клавиша §fK§7)\n" +
                        "§f/clancheck stop §7— остановить сканирование\n" +
                        "§f/clancheck setprovider ollama\n" +
                        "§f/clancheck setprovider <провайдер> <ключ>\n" +
                        "§7  Провайдеры: " + AiProvider.getAvailableProvidersString() + "\n" +
                        "§f/clancheck setmodel <модель> §7— модель Ollama (по умолч. qwen2.5:7b)\n" +
                        "§f/clancheck setkey imgbb <ключ> §7— ключ ImgBB\n" +
                        "§f/clancheck batch <1-64> §7— размер пачки для ИИ (по умолч. 21)\n" +
                        "§f/clancheck debug §7— отладочные сообщения вкл/выкл\n" +
                        "§f/clancheck cache clear|toggle §7— кэш проверок между сканами\n" +
                        "§f/clancheck status §7— статус мода"
                    ));
                    return 1;
                })
        );
    }

    private static String providerErrorMessage(String input) {
        return "§cНеизвестный провайдер: §f" + input +
               "\n§7Доступны: " + AiProvider.getAvailableProvidersString();
    }
}
