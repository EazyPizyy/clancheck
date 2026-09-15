package com.clancheck;

import com.clancheck.command.ClanCheckCommands;
import com.clancheck.config.ClanCheckConfig;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Точка входа клиентского мода ClanCheck.
 */
public class ClanCheckMod implements ClientModInitializer {

    public static final String MOD_ID = "clancheck";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static KeyBinding toggleKey;
    private static KeyBinding guiKey;

    public static KeyBinding getGuiKey() {
        return guiKey;
    }

    @Override
    public void onInitializeClient() {
        ClanCheckConfig.load();
        HudOverlay.register();

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.clancheck.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                "category.clancheck.main"
        ));

        guiKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.clancheck.gui",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_RIGHT_SHIFT,
                "category.clancheck.main"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) {
                ClanScanner.toggle();
            }
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                ClanCheckCommands.register(dispatcher)
        );

        LOGGER.info("[ClanCheck] Загружен успешно! Команды: /clancheck");
    }
}
