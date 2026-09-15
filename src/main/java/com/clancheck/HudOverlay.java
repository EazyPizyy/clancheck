package com.clancheck;

import com.clancheck.config.ClanCheckConfig;
import com.clancheck.gui.RenderUtils;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * Панель прогресса поверх HUD в стилистике современных визуалов.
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
        ClanCheckConfig cfg = ClanCheckConfig.getInstance();

        boolean hasViolations = ClanScanner.getViolationsFound() > 0;
        int accent = hasViolations ? cfg.violatorColor : cfg.accentColor;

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

        int w = textW + 14;
        int h = 6 + 12 + lines.length * 11 + 12 + 4;
        int x = ctx.getScaledWindowWidth() - w - 6;
        int y = 6;

        // Неоновое свечение HUD
        if (cfg.renderGlow) {
            RenderUtils.drawGlowBorder(ctx, x, y, w, h, accent, 2);
        }

        // Фон и 1px рамка
        RenderUtils.drawRect(ctx, x, y, w, h, 0xEE0D0E15);
        RenderUtils.drawBorder(ctx, x, y, w, h, 0xFF222536);

        // Градиентная полоска вверху
        RenderUtils.drawGradientHorizontal(ctx, x + 1, y + 1, w - 2, 2, accent, RenderUtils.interpolateColor(accent, 0xFFFFFFFF, 0.35f));

        // Заголовок с мигающим индикатором работы
        boolean blink = (System.currentTimeMillis() / 600) % 2 == 0;
        String dot = blink ? "● " : "  ";
        ctx.drawTextWithShadow(tr, dot + "ClanCheck", x + 6, y + 6, accent);

        int ty = y + 6 + 12;
        for (String s : lines) {
            ctx.drawTextWithShadow(tr, s, x + 6, ty, 0xFFE0E5F5);
            ty += 11;
        }
        ctx.drawTextWithShadow(tr, action, x + 6, ty, 0xFF8A92A8);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
