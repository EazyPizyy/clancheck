package com.clancheck;

import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * Панель прогресса поверх HUD, пока идёт скан: страница, счётчики, время,
 * текущее действие. Всё, что раньше тонуло в чате, теперь видно всегда.
 */
public final class HudOverlay {

    private HudOverlay() {}

    public static void register() {
        HudRenderCallback.EVENT.register(HudOverlay::render);
    }

    private static void render(DrawContext ctx, float tickDelta) {
        if (!ClanScanner.isRunning()) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden) return;
        TextRenderer tr = mc.textRenderer;

        boolean hasViolations = ClanScanner.getViolationsFound() > 0;
        int accent = hasViolations ? 0xFFFF5555 : 0xFF3DDC84;

        long sec = Math.max(0, (System.currentTimeMillis() - ClanScanner.getScanStartMs()) / 1000);
        String time = sec / 60 + ":" + String.format("%02d", sec % 60);
        String action = truncate(ClanScanner.getStatus(), 34);

        String[] lines = {
                "Страница: " + ClanScanner.getPagesScanned(),
                "Проверено: " + ClanScanner.getClansChecked(),
                "Нарушений: " + ClanScanner.getViolationsFound(),
                "Время: " + time,
        };

        int textW = tr.getWidth("ClanCheck");
        for (String s : lines) textW = Math.max(textW, tr.getWidth(s));
        textW = Math.max(textW, tr.getWidth(action));

        int w = textW + 12;
        int h = 6 + 12 + lines.length * 11 + 12 + 4; // заголовок + строки + действие
        int x = ctx.getScaledWindowWidth() - w - 4;
        int y = 4;

        // Фон и рамка
        ctx.fill(x, y, x + w, y + h, 0xB00E0E12);
        ctx.fill(x, y, x + w, y + 1, accent);
        ctx.fill(x, y + h - 1, x + w, y + h, accent);
        ctx.fill(x, y, x + 1, y + h, accent);
        ctx.fill(x + w - 1, y, x + w, y + h, accent);

        // Заголовок с мигающим индикатором работы
        boolean blink = (System.currentTimeMillis() / 600) % 2 == 0;
        String dot = blink ? "● " : "  ";
        ctx.drawTextWithShadow(tr, dot + "ClanCheck", x + 6, y + 5, accent);

        int ty = y + 5 + 12;
        for (String s : lines) {
            ctx.drawTextWithShadow(tr, s, x + 6, ty, 0xFFE0E0E0);
            ty += 11;
        }
        ctx.drawTextWithShadow(tr, action, x + 6, ty, 0xFF9E9E9E);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
