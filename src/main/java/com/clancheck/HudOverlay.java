package com.clancheck;

import com.clancheck.config.ClanCheckConfig;
import com.clancheck.gui.RenderUtils;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

import net.minecraft.client.gui.screen.ingame.HandledScreen;

/**
 * Панель прогресса поверх HUD в стилистике современных визуалов.
 * Поддерживает перетаскивание мышкой по экрану в любых контейнерах.
 */
public final class HudOverlay {

    private static boolean dragging = false;
    private static double dragOffsetX = 0;
    private static double dragOffsetY = 0;
    private static int lastX = 0;
    private static int lastY = 0;
    private static int lastW = 0;
    private static int lastH = 0;

    private HudOverlay() {}

    public static void register() {
        HudRenderCallback.EVENT.register((ctx, tickDelta) -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            // Если открыт контейнер, рендерим поверх него в HandledScreenMixin
            if (mc.currentScreen instanceof HandledScreen) return;
            render(ctx);
        });
    }

    public static void render(DrawContext ctx) {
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

        int w = textW + 16;
        int h = 6 + 12 + lines.length * 11 + 12 + 4;
        int screenW = ctx.getScaledWindowWidth();
        int screenH = ctx.getScaledWindowHeight();

        int x;
        int y;
        if (cfg.hudX < 0 || cfg.hudY < 0) {
            x = screenW - w - 6;
            y = 6;
        } else {
            x = Math.max(0, Math.min(cfg.hudX, screenW - w));
            y = Math.max(0, Math.min(cfg.hudY, screenH - h));
        }

        lastX = x;
        lastY = y;
        lastW = w;
        lastH = h;

        // Неоновое свечение HUD
        if (cfg.renderGlow) {
            RenderUtils.drawGlowBorder(ctx, x, y, w, h, accent, dragging ? 3 : 2);
        }

        // Фон и 1px рамка (подсвечивается при перетаскивании)
        int border = dragging ? 0xFFFFFFFF : 0xFF222536;
        RenderUtils.drawRect(ctx, x, y, w, h, 0xEE0D0E15);
        RenderUtils.drawBorder(ctx, x, y, w, h, border);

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

    public static boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!ClanScanner.isRunning() || button != 0) return false;

        if (mouseX >= lastX && mouseX <= lastX + lastW && mouseY >= lastY && mouseY <= lastY + lastH) {
            dragging = true;
            dragOffsetX = mouseX - lastX;
            dragOffsetY = mouseY - lastY;
            return true;
        }
        return false;
    }

    public static boolean mouseDragged(double mouseX, double mouseY, int button, int screenWidth, int screenHeight) {
        if (!dragging || button != 0) return false;

        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
        int newX = (int) Math.round(mouseX - dragOffsetX);
        int newY = (int) Math.round(mouseY - dragOffsetY);

        newX = Math.max(0, Math.min(newX, screenWidth - lastW));
        newY = Math.max(0, Math.min(newY, screenHeight - lastH));

        cfg.hudX = newX;
        cfg.hudY = newY;
        return true;
    }

    public static boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging && button == 0) {
            dragging = false;
            ClanCheckConfig.save();
            return true;
        }
        return false;
    }

    public static boolean isHovered(double mouseX, double mouseY) {
        if (!ClanScanner.isRunning()) return false;
        return mouseX >= lastX && mouseX <= lastX + lastW && mouseY >= lastY && mouseY <= lastY + lastH;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
