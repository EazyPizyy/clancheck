package com.clancheck;

import com.clancheck.config.ClanCheckConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.toast.SystemToast;
import net.minecraft.text.Text;

/** Сообщения игроку: чат, отладка, тосты. Потокобезопасно. */
public final class ChatUtil {

    private ChatUtil() {}

    public static void send(String msg) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.player != null)
                client.player.sendMessage(Text.literal(msg), false);
        });
    }

    /** Отладочные сообщения — только при включённом /clancheck debug. */
    public static void debug(String msg) {
        if (ClanCheckConfig.getInstance().debug) {
            send("§8[DEBUG] §7" + msg);
        }
    }

    /** Всплывающее уведомление в углу экрана. */
    public static void toast(String title, String description) {
        MinecraftClient client = MinecraftClient.getInstance();
        String t = truncate(title, 80);
        String d = description == null ? null : truncate(description, 120);
        client.execute(() -> SystemToast.show(
                client.getToastManager(),
                SystemToast.Type.PERIODIC_NOTIFICATION,
                Text.literal(t),
                d == null ? null : Text.literal(d)
        ));
    }

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
