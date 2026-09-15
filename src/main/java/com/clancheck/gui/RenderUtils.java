package com.clancheck.gui;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * Вспомогательные утилиты для стильного рендеринга GUI в стиле чит-клиентов.
 */
public final class RenderUtils {

    private RenderUtils() {}

    public static void drawRect(DrawContext ctx, int x, int y, int w, int h, int color) {
        ctx.fill(x, y, x + w, y + h, color);
    }

    public static void drawBorder(DrawContext ctx, int x, int y, int w, int h, int color) {
        ctx.fill(x, y, x + w, y + 1, color);
        ctx.fill(x, y + h - 1, x + w, y + h, color);
        ctx.fill(x, y + 1, x + 1, y + h - 1, color);
        ctx.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    /**
     * Плавная неоновая подсветка (Glow Effect) вокруг прямоугольника.
     */
    public static void drawGlowBorder(DrawContext ctx, int x, int y, int w, int h, int color, int depth) {
        int a = (color >> 24) & 0xFF;
        int rgb = color & 0x00FFFFFF;
        for (int i = 1; i <= depth; i++) {
            int glowAlpha = Math.max(0, (a / (i * 2 + 1)));
            int glowColor = (glowAlpha << 24) | rgb;
            drawBorder(ctx, x - i, y - i, w + i * 2, h + i * 2, glowColor);
        }
    }

    /**
     * Горизонтальный градиент (акцентная полоса).
     */
    public static void drawGradientHorizontal(DrawContext ctx, int x, int y, int w, int h, int startColor, int endColor) {
        if (w <= 0 || h <= 0) return;
        int steps = Math.min(w, 64);
        float stepW = (float) w / steps;
        for (int i = 0; i < steps; i++) {
            float t = (float) i / (steps - 1);
            int color = interpolateColor(startColor, endColor, t);
            int sx = x + (int) (i * stepW);
            int ex = x + (int) ((i + 1) * stepW);
            if (i == steps - 1) ex = x + w;
            ctx.fill(sx, y, ex, y + h, color);
        }
    }

    /**
     * Интерполяция двух цветов в формате ARGB.
     */
    public static int interpolateColor(int color1, int color2, float factor) {
        factor = Math.max(0f, Math.min(1f, factor));
        int a1 = (color1 >> 24) & 0xFF, r1 = (color1 >> 16) & 0xFF, g1 = (color1 >> 8) & 0xFF, b1 = color1 & 0xFF;
        int a2 = (color2 >> 24) & 0xFF, r2 = (color2 >> 16) & 0xFF, g2 = (color2 >> 8) & 0xFF, b2 = color2 & 0xFF;

        int a = (int) (a1 + (a2 - a1) * factor);
        int r = (int) (r1 + (r2 - r1) * factor);
        int g = (int) (g1 + (g2 - g1) * factor);
        int b = (int) (b1 + (b2 - b1) * factor);

        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * Стилизованный тумблер (Toggle Switch).
     */
    public static void drawToggle(DrawContext ctx, int x, int y, boolean active, int accentColor) {
        int w = 22;
        int h = 11;
        int bg = active ? (0xCC000000 | (accentColor & 0x00FFFFFF)) : 0xFF232533;
        int border = active ? accentColor : 0xFF3D4155;

        // Корпус тумблера
        drawRect(ctx, x, y, w, h, bg);
        drawBorder(ctx, x, y, w, h, border);

        // Бегунок (Thumb)
        int thumbW = 7;
        int thumbX = active ? (x + w - thumbW - 2) : (x + 2);
        int thumbColor = active ? 0xFFFFFFFF : 0xFFA0A5BD;
        drawRect(ctx, thumbX, y + 2, thumbW, h - 4, thumbColor);
    }

    /**
     * Стилизованный слайдер (Slider).
     */
    public static void drawSlider(DrawContext ctx, TextRenderer tr, int x, int y, int w, int h,
                                  float progress, String label, String valueText, int accentColor) {
        progress = Math.max(0f, Math.min(1f, progress));

        // Текст заголовка и значения
        ctx.drawTextWithShadow(tr, label, x, y, 0xFFD8DCF0);
        int valW = tr.getWidth(valueText);
        ctx.drawTextWithShadow(tr, valueText, x + w - valW, y, accentColor);

        // Дорожка слайдера
        int trackY = y + 12;
        int trackH = 4;
        drawRect(ctx, x, trackY, w, trackH, 0xFF232533);
        drawBorder(ctx, x, trackY, w, trackH, 0xFF353849);

        // Заполненная часть
        int fillW = (int) (w * progress);
        if (fillW > 0) {
            drawRect(ctx, x, trackY, fillW, trackH, accentColor);
        }

        // Ручка ползунка
        int knobX = x + fillW - 3;
        knobX = Math.max(x, Math.min(x + w - 6, knobX));
        drawRect(ctx, knobX, trackY - 2, 6, trackH + 4, 0xFFFFFFFF);
        drawBorder(ctx, knobX, trackY - 2, 6, trackH + 4, accentColor);
    }
}
