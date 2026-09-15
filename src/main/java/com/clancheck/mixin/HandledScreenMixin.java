package com.clancheck.mixin;

import com.clancheck.ClanScanner;
import com.clancheck.HudOverlay;
import com.clancheck.config.ClanCheckConfig;
import com.clancheck.gui.ClanSettingsGui;
import com.clancheck.gui.RenderUtils;
import com.clancheck.scanner.ScreenNavigator;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.screen.GenericContainerScreenHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HandledScreen.class)
public class HandledScreenMixin {

    private static final int BTN_W = 56;
    private static final int BTN_H = 12;
    private static final int OPT_W = 16;

    /**
     * Отрисовка информационной панели сканирования поверх любых контейнеров без затемнения.
     */
    @Inject(method = "render", at = @At("TAIL"))
    private void onRenderTail(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        HudOverlay.render(context);
    }

    /**
     * Рисуем кнопки управления и окно настроек поверх GUI только в меню кланов.
     */
    @Inject(method = "drawMouseoverTooltip", at = @At("HEAD"))
    private void onRender(DrawContext context, int mouseX, int mouseY, CallbackInfo ci) {
        HandledScreen<?> self = (HandledScreen<?>) (Object) this;
        if (!(self instanceof GenericContainerScreen containerScreen)) return;
        if (!ScreenNavigator.isClanMenu(containerScreen)) return;

        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
        HandledScreenAccessor acc = (HandledScreenAccessor) self;
        int accent = cfg.accentColor;

        drawViolatorFrames(context, containerScreen, acc, cfg);

        // Позиция кнопки сканирования
        int bx = acc.getX() + acc.getBackgroundWidth() - BTN_W - 2;
        int by = acc.getY() - BTN_H - 2;

        // Позиция кнопки настроек ⚙
        int ox = bx - OPT_W - 3;
        int oy = by;

        boolean running = ClanScanner.isRunning();
        boolean btnHovered = mouseX >= bx && mouseX <= bx + BTN_W && mouseY >= by && mouseY <= by + BTN_H;
        boolean optHovered = mouseX >= ox && mouseX <= ox + OPT_W && mouseY >= oy && mouseY <= oy + BTN_H;

        // 1. Кнопка настроек ⚙
        int optBg = cfg.guiOpen ? (0xCC000000 | (accent & 0x00FFFFFF)) : (optHovered ? 0xFF2A2D3D : 0xFF141622);
        int optBorder = (cfg.guiOpen || optHovered) ? accent : 0xFF35394F;
        RenderUtils.drawRect(context, ox, oy, OPT_W, BTN_H, optBg);
        RenderUtils.drawBorder(context, ox, oy, OPT_W, BTN_H, optBorder);
        context.drawCenteredTextWithShadow(
                MinecraftClient.getInstance().textRenderer,
                "⚙",
                ox + OPT_W / 2,
                oy + BTN_H / 2 - 3,
                cfg.guiOpen ? 0xFFFFFFFF : (optHovered ? 0xFFFFFFFF : 0xFFA4ABC4)
        );

        // 2. Кнопка Скан / Стоп
        int bg = running
                ? (btnHovered ? 0xFF8B0000 : 0xFFAA0000)
                : (btnHovered ? (0xDD000000 | (accent & 0x00FFFFFF)) : (0x99000000 | (accent & 0x00FFFFFF)));
        int border = btnHovered ? 0xFFFFFFFF : (running ? 0xFFFF6666 : accent);

        RenderUtils.drawRect(context, bx, by, BTN_W, BTN_H, bg);
        RenderUtils.drawBorder(context, bx, by, BTN_W, BTN_H, border);

        String label = running ? "■ Стоп" : "► Скан";
        int textColor = running ? 0xFFFF6666 : 0xFFFFFFFF;
        context.drawCenteredTextWithShadow(
                MinecraftClient.getInstance().textRenderer,
                label,
                bx + BTN_W / 2,
                by + BTN_H / 2 - 3,
                textColor
        );

        // 3. Отрисовка окна настроек ClanSettingsGui
        if (cfg.guiOpen) {
            int winX = getSettingsWinX(acc, self.width);
            int winY = getSettingsWinY(acc);
            ClanSettingsGui.render(context, mouseX, mouseY, winX, winY);
        }
    }

    /**
     * Подсветка слотов нарушителей с учётом кастомных цветов и свечения.
     */
    private void drawViolatorFrames(DrawContext context, GenericContainerScreen screen,
                                    HandledScreenAccessor acc, ClanCheckConfig cfg) {
        if (!ClanScanner.isRunning()) return;

        GenericContainerScreenHandler handler = screen.getScreenHandler();
        int containerSlots = handler.getRows() * 9;
        int guiX = acc.getX();
        int guiY = acc.getY();
        int violColor = cfg.violatorColor;
        int fillAlpha = (0x35000000 | (violColor & 0x00FFFFFF));

        for (int i = 0; i < containerSlots; i++) {
            if (!ClanScanner.isViolatorSlot(i)) continue;

            int sx = ScreenNavigator.getSlotX(guiX, i);
            int sy = ScreenNavigator.getSlotY(guiY, i);

            // Мягкая заливка слота и яркая рамка
            RenderUtils.drawRect(context, sx, sy, 16, 16, fillAlpha);
            RenderUtils.drawBorder(context, sx - 1, sy - 1, 18, 18, violColor);

            if (cfg.renderGlow) {
                RenderUtils.drawGlowBorder(context, sx - 1, sy - 1, 18, 18, violColor, 1);
            }
        }
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void onMouseClicked(double mouseX, double mouseY, int button,
                                CallbackInfoReturnable<Boolean> cir) {
        if (HudOverlay.mouseClicked(mouseX, mouseY, button)) {
            cir.setReturnValue(true);
            return;
        }

        HandledScreen<?> self = (HandledScreen<?>) (Object) this;
        if (!(self instanceof GenericContainerScreen containerScreen)) return;
        if (!ScreenNavigator.isClanMenu(containerScreen)) return;
        if (button != 0) return;

        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
        HandledScreenAccessor acc = (HandledScreenAccessor) self;

        int bx = acc.getX() + acc.getBackgroundWidth() - BTN_W - 2;
        int by = acc.getY() - BTN_H - 2;
        int ox = bx - OPT_W - 3;
        int oy = by;

        // Клик по кнопке ⚙
        if (mouseX >= ox && mouseX <= ox + OPT_W && mouseY >= oy && mouseY <= oy + BTN_H) {
            cfg.guiOpen = !cfg.guiOpen;
            ClanCheckConfig.save();
            cir.setReturnValue(true);
            return;
        }

        // Клик по кнопке Скан / Стоп
        if (mouseX >= bx && mouseX <= bx + BTN_W && mouseY >= by && mouseY <= by + BTN_H) {
            ClanScanner.toggle();
            cir.setReturnValue(true);
            return;
        }

        // Клик по окну настроек
        if (cfg.guiOpen) {
            int winX = getSettingsWinX(acc, self.width);
            int winY = getSettingsWinY(acc);
            if (ClanSettingsGui.mouseClicked(mouseX, mouseY, button, winX, winY)) {
                cir.setReturnValue(true);
            }
        }
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void onMouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY,
                                CallbackInfoReturnable<Boolean> cir) {
        HandledScreen<?> self = (HandledScreen<?>) (Object) this;
        if (HudOverlay.mouseDragged(mouseX, mouseY, button, self.width, self.height)) {
            cir.setReturnValue(true);
            return;
        }

        if (!(self instanceof GenericContainerScreen containerScreen)) return;
        if (!ScreenNavigator.isClanMenu(containerScreen)) return;

        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
        if (cfg.guiOpen) {
            HandledScreenAccessor acc = (HandledScreenAccessor) self;
            int winX = getSettingsWinX(acc, self.width);
            int winY = getSettingsWinY(acc);
            if (ClanSettingsGui.mouseDragged(mouseX, mouseY, button, winX, winY)) {
                cir.setReturnValue(true);
            }
        }
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void onMouseReleased(double mouseX, double mouseY, int button,
                                 CallbackInfoReturnable<Boolean> cir) {
        if (HudOverlay.mouseReleased(mouseX, mouseY, button)) {
            cir.setReturnValue(true);
            return;
        }

        HandledScreen<?> self = (HandledScreen<?>) (Object) this;
        if (!(self instanceof GenericContainerScreen containerScreen)) return;
        if (!ScreenNavigator.isClanMenu(containerScreen)) return;

        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
        if (cfg.guiOpen) {
            if (ClanSettingsGui.mouseReleased(mouseX, mouseY, button)) {
                cir.setReturnValue(true);
            }
        }
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void onKeyPressed(int keyCode, int scanCode, int modifiers,
                              CallbackInfoReturnable<Boolean> cir) {
        HandledScreen<?> self = (HandledScreen<?>) (Object) this;
        if (!(self instanceof GenericContainerScreen containerScreen)) return;
        if (!ScreenNavigator.isClanMenu(containerScreen)) return;

        if (com.clancheck.ClanCheckMod.getGuiKey().matchesKey(keyCode, scanCode)) {
            ClanCheckConfig cfg = ClanCheckConfig.getInstance();
            cfg.guiOpen = !cfg.guiOpen;
            ClanCheckConfig.save();
            cir.setReturnValue(true);
        }
    }

    private int getSettingsWinX(HandledScreenAccessor acc, int screenWidth) {
        int winW = ClanSettingsGui.WIDTH;
        int winX = acc.getX() + acc.getBackgroundWidth() + 4;
        if (winX + winW > screenWidth) {
            winX = acc.getX() - winW - 4;
            if (winX < 0) {
                winX = Math.max(0, (screenWidth - winW) / 2);
            }
        }
        return winX;
    }

    private int getSettingsWinY(HandledScreenAccessor acc) {
        return Math.max(4, acc.getY());
    }
}
