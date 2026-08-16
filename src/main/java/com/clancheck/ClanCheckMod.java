package com.clancheck;

import com.clancheck.config.ClanCheckConfig;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.*;

public class ClanCheckMod implements ClientModInitializer {

    public static final String MOD_ID = "clancheck";
    private static KeyBinding toggleKey;

    @Override
    public void onInitializeClient() {
        ClanCheckConfig.load();

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.clancheck.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                "category.clancheck.main"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) ClanScanner.toggle();
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(
                literal("clancheck")

                    // /clancheck setprovider <провайдер> [ключ]
                    // для ollama ключ не нужен
                    .then(literal("setprovider")
                        .then(argument("provider", StringArgumentType.word())
                            // без ключа — для ollama
                            .executes(ctx -> {
                                String provider = StringArgumentType.getString(ctx, "provider").toLowerCase();
                                if (!isValidProvider(provider)) {
                                    ctx.getSource().sendFeedback(Text.literal(providerError(provider)));
                                    return 0;
                                }
                                if (!provider.equals("ollama")) {
                                    ctx.getSource().sendFeedback(Text.literal(
                                        "§eДля §f" + provider + " §eнужен ключ: §f/clancheck setprovider " + provider + " <ключ>"
                                    ));
                                    return 0;
                                }
                                ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                                cfg.aiProvider = provider;
                                cfg.aiApiKey   = "";
                                ClanCheckConfig.save();
                                ctx.getSource().sendFeedback(Text.literal(
                                    "§aПровайдер §fOllama §aсохранён! Модель: §f" + cfg.ollamaModel +
                                    "\n§7Сменить модель: §f/clancheck setmodel <модель>"
                                ));
                                return 1;
                            })
                            // с ключом — для всех остальных
                            .then(argument("key", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    String provider = StringArgumentType.getString(ctx, "provider").toLowerCase();
                                    String key      = StringArgumentType.getString(ctx, "key");
                                    if (!isValidProvider(provider)) {
                                        ctx.getSource().sendFeedback(Text.literal(providerError(provider)));
                                        return 0;
                                    }
                                    ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                                    cfg.aiProvider = provider;
                                    cfg.aiApiKey   = key;
                                    ClanCheckConfig.save();
                                    ctx.getSource().sendFeedback(Text.literal(
                                        "§aПровайдер §f" + provider + " §aсохранён!"
                                    ));
                                    return 1;
                                })
                            )
                        )
                    )

                    // /clancheck setmodel <модель> — для ollama
                    .then(literal("setmodel")
                        .then(argument("model", StringArgumentType.greedyString())
                            .executes(ctx -> {
                                String model = StringArgumentType.getString(ctx, "model");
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
                                    String key = StringArgumentType.getString(ctx, "key");
                                    ClanCheckConfig.getInstance().imgbbApiKey = key;
                                    ClanCheckConfig.save();
                                    ctx.getSource().sendFeedback(Text.literal("§aImgBB API ключ сохранён!"));
                                    return 1;
                                })
                            )
                        )
                    )

                    // /clancheck status
                    .then(literal("status")
                        .executes(ctx -> {
                            ClanCheckConfig cfg = ClanCheckConfig.getInstance();
                            boolean isOllama = "ollama".equals(cfg.aiProvider);
                            boolean aiOk     = isOllama
                                    ? !cfg.aiProvider.isBlank()
                                    : (cfg.aiApiKey != null && !cfg.aiApiKey.isBlank());
                            boolean imgbbOk  = cfg.imgbbApiKey != null && !cfg.imgbbApiKey.isBlank();
                            String provStr   = (cfg.aiProvider != null && !cfg.aiProvider.isBlank())
                                    ? cfg.aiProvider : "§cне задан";
                            String modelStr  = isOllama ? " §7(модель: §f" + cfg.ollamaModel + "§7)" : "";

                            ctx.getSource().sendFeedback(Text.literal(
                                "§e=== ClanCheck статус ===\n" +
                                "§7Провайдер: §f" + provStr + modelStr + "\n" +
                                "§7AI ключ:   " + (isOllama ? "§a✔ локально" : (aiOk ? "§a✔ задан" : "§c✘ не задан")) + "\n" +
                                "§7ImgBB:     " + (imgbbOk ? "§a✔ задан" : "§c✘ не задан") + "\n" +
                                "§7Скан:      " + (ClanScanner.isRunning() ? "§aактивен" : "§cостановлен") + "\n" +
                                "§7Логи: §f" + LogManager.getLogDir().toAbsolutePath()
                            ));
                            return 1;
                        })
                    )

                    // /clancheck stop
                    .then(literal("stop")
                        .executes(ctx -> { ClanScanner.stop(); return 1; })
                    )

                    // /clancheck help
                    .executes(ctx -> {
                        ctx.getSource().sendFeedback(Text.literal(
                            "§e=== ClanCheck команды ===\n" +
                            "§f/clancheck setprovider ollama\n" +
                            "§f/clancheck setprovider <провайдер> <ключ>\n" +
                            "§7  Провайдеры: §fgemini§7, §fopenai§7, §fdeepseek§7, §fopenrouter§7, §follama\n" +
                            "§f/clancheck setmodel <модель> §7— модель Ollama (по умолч. qwen2.5:3b)\n" +
                            "§f/clancheck setkey imgbb <ключ> §7— ключ ImgBB\n" +
                            "§f/clancheck status §7— статус мода\n" +
                            "§f/clancheck stop §7— остановить сканирование"
                        ));
                        return 1;
                    })
            )
        );

        System.out.println("[ClanCheck] Загружен! Команды: /clancheck");
    }

    private static boolean isValidProvider(String p) {
        return p.equals("gemini") || p.equals("openai")
            || p.equals("deepseek") || p.equals("openrouter")
            || p.equals("ollama");
    }

    private static String providerError(String p) {
        return "§cНеизвестный провайдер: §f" + p +
               "\n§7Доступны: §fgemini§7, §fopenai§7, §fdeepseek§7, §fopenrouter§7, §follama";
    }
}
