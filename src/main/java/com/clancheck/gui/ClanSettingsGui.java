package com.clancheck.gui;

import com.clancheck.ChatUtil;
import com.clancheck.api.ImgBBApi;
import com.clancheck.command.AiProvider;
import com.clancheck.config.ClanCheckConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

import java.util.List;

/**
 * Кастомный визуальный интерфейс настроек в стиле чит-клиентов.
 */
public class ClanSettingsGui {

    public static final int WIDTH = 250;
    public static final int HEIGHT = 210;

    public enum Tab { VISUALS, SCANNER, KEYS }

    private static Tab currentTab = Tab.VISUALS;
    private static boolean draggingSlider = false;

    // Палитра предустановленных цветов для акцента
    private static final int[] ACCENT_PRESETS = {
            0xFF8A2BE2, // Neon Purple
            0xFF00FF7F, // Toxic SpringGreen
            0xFF00C8FF, // Acid Cyan/Blue
            0xFFFF2A55, // Blood Red
            0xFFFFB800, // Cyber Gold
            0xFFE2E8F0  // Clean White
    };

    // Палитра цветов для рамки нарушителей
    private static final int[] VIOLATOR_PRESETS = {
            0xFFFF3333, // Ярко-красный
            0xFFFF6600, // Огненно-оранжевый
            0xFFFF1493, // Deep Pink
            0xFFFFD700  // Золотисто-жёлтый
    };

    /**
     * Отрисовка окна настроек.
     */
    public static void render(DrawContext ctx, int mouseX, int mouseY, int x, int y) {
        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
        MinecraftClient mc = MinecraftClient.getInstance();
        TextRenderer tr = mc.textRenderer;

        int accent = cfg.accentColor;
        boolean glow = cfg.renderGlow;

        // Внешнее свечение
        if (glow) {
            RenderUtils.drawGlowBorder(ctx, x, y, WIDTH, HEIGHT, accent, 3);
        }

        // Фон панели
        RenderUtils.drawRect(ctx, x, y, WIDTH, HEIGHT, 0xF00D0E16);
        RenderUtils.drawBorder(ctx, x, y, WIDTH, HEIGHT, 0xFF222538);

        // Неоновая градиентная линия вверху
        RenderUtils.drawGradientHorizontal(ctx, x + 1, y + 1, WIDTH - 2, 2, accent, RenderUtils.interpolateColor(accent, 0xFFFFFFFF, 0.35f));

        // Шапка окна
        ctx.drawTextWithShadow(tr, "ClanCheck Settings", x + 8, y + 7, 0xFFFFFFFF);

        // Кнопка закрытия ✕
        int closeX = x + WIDTH - 16;
        int closeY = y + 6;
        boolean closeHovered = mouseX >= closeX && mouseX <= closeX + 10 && mouseY >= closeY && mouseY <= closeY + 10;
        ctx.drawTextWithShadow(tr, "✕", closeX, closeY, closeHovered ? 0xFFFF4444 : 0xFF888EA8);

        // Разделитель шапки
        RenderUtils.drawRect(ctx, x, y + 18, WIDTH, 1, 0xFF1D202F);

        // Вкладки (Tabs)
        renderTabs(ctx, tr, x, y + 20, mouseX, mouseY, accent);

        // Разделитель вкладок
        RenderUtils.drawRect(ctx, x, y + 36, WIDTH, 1, 0xFF1D202F);

        // Содержимое активной вкладки
        int contentY = y + 42;
        switch (currentTab) {
            case VISUALS -> renderVisualsTab(ctx, tr, x + 8, contentY, mouseX, mouseY, cfg, accent);
            case SCANNER -> renderScannerTab(ctx, tr, x + 8, contentY, mouseX, mouseY, cfg, accent);
            case KEYS    -> renderKeysTab(ctx, tr, x + 8, contentY, mouseX, mouseY, cfg, accent);
        }
    }

    private static void renderTabs(DrawContext ctx, TextRenderer tr, int x, int y, int mouseX, int mouseY, int accent) {
        Tab[] tabs = Tab.values();
        String[] titles = { "Визуалы", "Сканер", "Ключи" };
        int tabW = WIDTH / tabs.length;

        for (int i = 0; i < tabs.length; i++) {
            Tab t = tabs[i];
            int tx = x + i * tabW;
            boolean selected = (currentTab == t);
            boolean hovered = mouseX >= tx && mouseX < tx + tabW && mouseY >= y && mouseY < y + 16;

            int textColor = selected ? 0xFFFFFFFF : (hovered ? 0xFFC0C7DC : 0xFF7A8199);
            ctx.drawCenteredTextWithShadow(tr, titles[i], tx + tabW / 2, y + 4, textColor);

            if (selected) {
                RenderUtils.drawRect(ctx, tx + 6, y + 15, tabW - 12, 1, accent);
            }
        }
    }

    private static void renderVisualsTab(DrawContext ctx, TextRenderer tr, int x, int y, int mouseX, int mouseY, ClanCheckConfig cfg, int accent) {
        // Секция 1: Акцентный цвет
        ctx.drawTextWithShadow(tr, "АКЦЕНТНЫЙ ЦВЕТ (THEME)", x, y, 0xFF8A92A6);
        int swatchY = y + 12;
        int swatchW = 28;
        int swatchH = 14;

        for (int i = 0; i < ACCENT_PRESETS.length; i++) {
            int c = ACCENT_PRESETS[i];
            int sx = x + i * (swatchW + 6);
            boolean selected = (cfg.accentColor == c);
            boolean hovered = mouseX >= sx && mouseX <= sx + swatchW && mouseY >= swatchY && mouseY <= swatchY + swatchH;

            RenderUtils.drawRect(ctx, sx, swatchY, swatchW, swatchH, c);
            RenderUtils.drawBorder(ctx, sx, swatchY, swatchW, swatchH, selected ? 0xFFFFFFFF : (hovered ? 0xFFCCCCCC : 0xFF1D202F));
            if (selected) {
                ctx.drawCenteredTextWithShadow(tr, "✔", sx + swatchW / 2, swatchY + 3, 0xFFFFFFFF);
            }
        }

        // Секция 2: Цвет рамки нарушителей
        int sec2Y = y + 36;
        ctx.drawTextWithShadow(tr, "ЦВЕТ ПОДСВЕТКИ НАРУШИТЕЛЕЙ", x, sec2Y, 0xFF8A92A6);
        int violY = sec2Y + 12;
        for (int i = 0; i < VIOLATOR_PRESETS.length; i++) {
            int c = VIOLATOR_PRESETS[i];
            int sx = x + i * (swatchW + 6);
            boolean selected = (cfg.violatorColor == c);
            boolean hovered = mouseX >= sx && mouseX <= sx + swatchW && mouseY >= violY && mouseY <= violY + swatchH;

            RenderUtils.drawRect(ctx, sx, violY, swatchW, swatchH, c);
            RenderUtils.drawBorder(ctx, sx, violY, swatchW, swatchH, selected ? 0xFFFFFFFF : (hovered ? 0xFFCCCCCC : 0xFF1D202F));
            if (selected) {
                ctx.drawCenteredTextWithShadow(tr, "✔", sx + swatchW / 2, violY + 3, 0xFFFFFFFF);
            }
        }

        // Секция 3: Тумблер свечения
        int sec3Y = y + 74;
        ctx.drawTextWithShadow(tr, "Неоновое свечение (Glow)", x, sec3Y + 2, 0xFFD8DCF0);
        int toggleX = x + WIDTH - 42;
        RenderUtils.drawToggle(ctx, toggleX, sec3Y, cfg.renderGlow, accent);

        // Инфо подсказка
        int infoY = y + 104;
        RenderUtils.drawRect(ctx, x, infoY, WIDTH - 16, 42, 0xFF121420);
        RenderUtils.drawBorder(ctx, x, infoY, WIDTH - 16, 42, 0xFF23263B);
        ctx.drawTextWithShadow(tr, "§7Цвета применяются моментально:", x + 6, infoY + 6, 0xFFB0B6CE);
        ctx.drawTextWithShadow(tr, "§7меняется акцент HUD, кнопок и", x + 6, infoY + 18, 0xFF8A92A6);
        ctx.drawTextWithShadow(tr, "§7рамок опасных слотов на сервере.", x + 6, infoY + 28, 0xFF8A92A6);
    }

    private static void renderScannerTab(DrawContext ctx, TextRenderer tr, int x, int y, int mouseX, int mouseY, ClanCheckConfig cfg, int accent) {
        // Секция: Провайдер нейросети
        ctx.drawTextWithShadow(tr, "AI ПРОВАЙДЕР", x, y, 0xFF8A92A6);
        int provY = y + 11;
        AiProvider[] providers = AiProvider.values();
        int btnW = 44;
        int btnH = 14;

        for (int i = 0; i < providers.length; i++) {
            AiProvider p = providers[i];
            int bx = x + (i % 5) * (btnW + 3);
            boolean selected = p.getId().equalsIgnoreCase(cfg.aiProvider);
            boolean hovered = mouseX >= bx && mouseX <= bx + btnW && mouseY >= provY && mouseY <= provY + btnH;

            int bg = selected ? (0xDD000000 | (accent & 0x00FFFFFF)) : (hovered ? 0xFF252838 : 0xFF171926);
            RenderUtils.drawRect(ctx, bx, provY, btnW, btnH, bg);
            RenderUtils.drawBorder(ctx, bx, provY, btnW, btnH, selected ? accent : 0xFF2F3347);

            int textCol = selected ? 0xFFFFFFFF : 0xFFA6ADCC;
            ctx.drawCenteredTextWithShadow(tr, p.getId(), bx + btnW / 2, provY + 3, textCol);
        }

        // Секция: Размер пачки
        int sliderY = y + 36;
        float progress = (cfg.batchSize - 1) / 63.0f;
        RenderUtils.drawSlider(ctx, tr, x, sliderY, WIDTH - 16, 20, progress,
                "Пачка для ИИ", cfg.batchSize + " кланов", accent);

        // Секция: Тумблеры
        int tog1Y = y + 74;
        ctx.drawTextWithShadow(tr, "Кэш между сканами", x, tog1Y + 2, 0xFFD8DCF0);
        RenderUtils.drawToggle(ctx, x + WIDTH - 42, tog1Y, cfg.useCache, accent);

        int tog2Y = y + 96;
        ctx.drawTextWithShadow(tr, "Отладочные логи (Debug)", x, tog2Y + 2, 0xFFD8DCF0);
        RenderUtils.drawToggle(ctx, x + WIDTH - 42, tog2Y, cfg.debug, accent);

        // Подсказка снизу
        int bottomY = y + 122;
        ctx.drawTextWithShadow(tr, "§821 клан = ровно одна страница в меню.", x, bottomY, 0xFF707794);
    }

    private static void renderKeysTab(DrawContext ctx, TextRenderer tr, int x, int y, int mouseX, int mouseY, ClanCheckConfig cfg, int accent) {
        ctx.drawTextWithShadow(tr, "ПУЛ КЛЮЧЕЙ IMGBB", x, y, 0xFF8A92A6);

        List<String> keys = cfg.getImgbbKeys();
        int activeIdx = ImgBBApi.getActiveKeyIndex(keys.size());

        // Карточка статуса ключей
        int cardY = y + 12;
        RenderUtils.drawRect(ctx, x, cardY, WIDTH - 16, 50, 0xFF121420);
        RenderUtils.drawBorder(ctx, x, cardY, WIDTH - 16, 50, 0xFF23263B);

        ctx.drawTextWithShadow(tr, "Ключей в пуле: §f" + keys.size() + " шт.", x + 6, cardY + 6, 0xFFD8DCF0);
        if (keys.isEmpty()) {
            ctx.drawTextWithShadow(tr, "§cКлючи не заданы! (пруфы на диске)", x + 6, cardY + 18, 0xFFFF6666);
        } else {
            String activeKey = keys.get(activeIdx);
            ctx.drawTextWithShadow(tr, "Активный: §a#" + (activeIdx + 1) + " §f" + ImgBBApi.maskKey(activeKey), x + 6, cardY + 18, 0xFFD8DCF0);
            ctx.drawTextWithShadow(tr, "§7Авторотация: §aвключена при лимитах", x + 6, cardY + 30, 0xFF8E95AF);
        }

        // Кнопки управления ключами
        int btnY = y + 70;
        int btnW = (WIDTH - 22) / 2;

        // Кнопка сброса ротации
        boolean rHover = mouseX >= x && mouseX <= x + btnW && mouseY >= btnY && mouseY <= btnY + 16;
        RenderUtils.drawRect(ctx, x, btnY, btnW, 16, rHover ? 0xFF292C3D : 0xFF1A1C29);
        RenderUtils.drawBorder(ctx, x, btnY, btnW, 16, rHover ? accent : 0xFF2E3247);
        ctx.drawCenteredTextWithShadow(tr, "Сбросить ротацию", x + btnW / 2, btnY + 4, 0xFFE0E5F5);

        // Кнопка очистки
        int cX = x + btnW + 6;
        boolean cHover = mouseX >= cX && mouseX <= cX + btnW && mouseY >= btnY && mouseY <= btnY + 16;
        RenderUtils.drawRect(ctx, cX, btnY, btnW, 16, cHover ? 0xFF3D1A1A : 0xFF291414);
        RenderUtils.drawBorder(ctx, cX, btnY, btnW, 16, cHover ? 0xFFFF4444 : 0xFF4A2020);
        ctx.drawCenteredTextWithShadow(tr, "Очистить ключи", cX + btnW / 2, btnY + 4, 0xFFFF7777);

        // Подсказка добавления ключа
        int hintY = y + 98;
        ctx.drawTextWithShadow(tr, "§7Добавить новые ключи в пул:", x, hintY, 0xFF8E95AF);
        ctx.drawTextWithShadow(tr, "§f/clancheck addkey imgbb <ключ>", x, hintY + 12, accent);
        ctx.drawTextWithShadow(tr, "§8(поддерживается пачка через пробел)", x, hintY + 24, 0xFF6C738A);
    }

    /**
     * Обработка клика мыши по окну настроек.
     * @return true если клик был внутри окна настроек и поглощён.
     */
    public static boolean mouseClicked(double mouseX, double mouseY, int button, int winX, int winY) {
        if (button != 0) return false;
        if (mouseX < winX || mouseX > winX + WIDTH || mouseY < winY || mouseY > winY + HEIGHT) {
            return false;
        }

        ClanCheckConfig cfg = ClanCheckConfig.getInstance();

        // Клик по кнопке закрытия ✕
        int closeX = winX + WIDTH - 16;
        int closeY = winY + 6;
        if (mouseX >= closeX && mouseX <= closeX + 12 && mouseY >= closeY && mouseY <= closeY + 12) {
            cfg.guiOpen = false;
            ClanCheckConfig.save();
            return true;
        }

        // Клик по табам
        int tabY = winY + 20;
        if (mouseY >= tabY && mouseY <= tabY + 16) {
            int tabW = WIDTH / Tab.values().length;
            int idx = (int) ((mouseX - winX) / tabW);
            if (idx >= 0 && idx < Tab.values().length) {
                currentTab = Tab.values()[idx];
                return true;
            }
        }

        int contentX = winX + 8;
        int contentY = winY + 42;

        switch (currentTab) {
            case VISUALS -> {
                // Пресеты акцентного цвета
                int swatchY = contentY + 12;
                int swatchW = 28;
                int swatchH = 14;
                for (int i = 0; i < ACCENT_PRESETS.length; i++) {
                    int sx = contentX + i * (swatchW + 6);
                    if (mouseX >= sx && mouseX <= sx + swatchW && mouseY >= swatchY && mouseY <= swatchY + swatchH) {
                        cfg.accentColor = ACCENT_PRESETS[i];
                        ClanCheckConfig.save();
                        return true;
                    }
                }

                // Пресеты цвета нарушителей
                int violY = contentY + 48;
                for (int i = 0; i < VIOLATOR_PRESETS.length; i++) {
                    int sx = contentX + i * (swatchW + 6);
                    if (mouseX >= sx && mouseX <= sx + swatchW && mouseY >= violY && mouseY <= violY + swatchH) {
                        cfg.violatorColor = VIOLATOR_PRESETS[i];
                        ClanCheckConfig.save();
                        return true;
                    }
                }

                // Тумблер свечения
                int togY = contentY + 74;
                int togX = contentX + WIDTH - 42;
                if (mouseX >= togX && mouseX <= togX + 22 && mouseY >= togY && mouseY <= togY + 11) {
                    cfg.renderGlow = !cfg.renderGlow;
                    ClanCheckConfig.save();
                    return true;
                }
            }
            case SCANNER -> {
                // Выбор провайдера
                int provY = contentY + 11;
                AiProvider[] providers = AiProvider.values();
                int btnW = 44;
                int btnH = 14;
                for (int i = 0; i < providers.length; i++) {
                    int bx = contentX + (i % 5) * (btnW + 3);
                    if (mouseX >= bx && mouseX <= bx + btnW && mouseY >= provY && mouseY <= provY + btnH) {
                        cfg.aiProvider = providers[i].getId();
                        ClanCheckConfig.save();
                        return true;
                    }
                }

                // Слайдер пачки
                int sliderY = contentY + 36 + 10;
                int sliderW = WIDTH - 16;
                if (mouseX >= contentX && mouseX <= contentX + sliderW && mouseY >= sliderY - 4 && mouseY <= sliderY + 8) {
                    draggingSlider = true;
                    updateBatchSlider(mouseX, contentX, sliderW, cfg);
                    return true;
                }

                // Тумблер кэша
                int tog1Y = contentY + 74;
                int togX = contentX + WIDTH - 42;
                if (mouseX >= togX && mouseX <= togX + 22 && mouseY >= tog1Y && mouseY <= tog1Y + 11) {
                    cfg.useCache = !cfg.useCache;
                    ClanCheckConfig.save();
                    return true;
                }

                // Тумблер отладки
                int tog2Y = contentY + 96;
                if (mouseX >= togX && mouseX <= togX + 22 && mouseY >= tog2Y && mouseY <= tog2Y + 11) {
                    cfg.debug = !cfg.debug;
                    ClanCheckConfig.save();
                    return true;
                }
            }
            case KEYS -> {
                int btnY = contentY + 70;
                int btnW = (WIDTH - 22) / 2;

                // Сброс ротации
                if (mouseX >= contentX && mouseX <= contentX + btnW && mouseY >= btnY && mouseY <= btnY + 16) {
                    ImgBBApi.resetRotation();
                    ChatUtil.send("§aИндекс ротации ImgBB сброшен на первый ключ.");
                    return true;
                }

                // Очистить ключи
                int cX = contentX + btnW + 6;
                if (mouseX >= cX && mouseX <= cX + btnW && mouseY >= btnY && mouseY <= btnY + 16) {
                    cfg.clearImgbbKeys();
                    ClanCheckConfig.save();
                    ImgBBApi.resetRotation();
                    ChatUtil.send("§aВсе ключи ImgBB удалены.");
                    return true;
                }
            }
        }

        return true;
    }

    public static boolean mouseDragged(double mouseX, double mouseY, int button, int winX, int winY) {
        if (button == 0 && draggingSlider && currentTab == Tab.SCANNER) {
            int contentX = winX + 8;
            int sliderW = WIDTH - 16;
            updateBatchSlider(mouseX, contentX, sliderW, ClanCheckConfig.getInstance());
            return true;
        }
        return false;
    }

    public static boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && draggingSlider) {
            draggingSlider = false;
            ClanCheckConfig.save();
            return true;
        }
        return false;
    }

    private static void updateBatchSlider(double mouseX, int sliderX, int sliderW, ClanCheckConfig cfg) {
        float ratio = (float) ((mouseX - sliderX) / sliderW);
        ratio = Math.max(0f, Math.min(1f, ratio));
        cfg.batchSize = Math.round(1 + ratio * 63);
    }
}
