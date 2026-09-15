package com.clancheck.mixin;

import com.clancheck.ClanScanner;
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

    private static final int BTN_W = 60;
    private static final int BTN_H = 12;

    /**
     * Рисуем кнопку поверх GUI только если открыт список кланов.
     * Инжектимся в drawMouseoverTooltip (перед отрисовкой тултипа),
     * чтобы тултип не перекрывался кнопкой. Слоты к этому моменту
     * уже отрисованы — здесь же подсвечиваем нарушителей красным.
     */
    @Inject(method = "drawMouseoverTooltip", at = @At("HEAD"))
    private void onRender(DrawContext context, int mouseX, int mouseY, CallbackInfo ci) {
        HandledScreen<?> self = (HandledScreen<?>) (Object) this;
        if (!(self instanceof GenericContainerScreen containerScreen)) return;
        if (!ScreenNavigator.isClanMenu(containerScreen)) return;

        HandledScreenAccessor acc = (HandledScreenAccessor) self;

        drawViolatorFrames(context, containerScreen, acc);

        int bx = acc.getX() + acc.getBackgroundWidth() - BTN_W - 2;
        int by = acc.getY() - BTN_H - 2;

        boolean running = ClanScanner.isRunning();
        boolean hovered = mouseX >= bx && mouseX <= bx + BTN_W
                       && mouseY >= by && mouseY <= by + BTN_H;

        // Фон
        int bg = running
                ? (hovered ? 0xFF8B0000 : 0xFFAA0000)
                : (hovered ? 0xFF1A6E1A : 0xFF1A5C1A);
        context.fill(bx, by, bx + BTN_W, by + BTN_H, bg);

        // Рамка
        int border = hovered ? 0xFFFFFFFF : 0xFF888888;
        context.fill(bx,             by,             bx + BTN_W, by + 1,      border);
        context.fill(bx,             by + BTN_H - 1, bx + BTN_W, by + BTN_H,  border);
        context.fill(bx,             by,             bx + 1,     by + BTN_H,  border);
        context.fill(bx + BTN_W - 1, by,             bx + BTN_W, by + BTN_H,  border);

        // Текст
        String label = running ? "\u25a0 Стоп" : "\u25ba Скан";
        int textColor = running ? 0xFFFF6666 : 0xFF66FF66;
        context.drawCenteredTextWithShadow(
                MinecraftClient.getInstance().textRenderer,
                label,
                bx + BTN_W / 2,
                by + BTN_H / 2 - 3,
                textColor
        );
    }

    /**
     * Красная рамка вокруг слотов, которые ИИ (или локальный фильтр) пометил
     * нарушителями. Модератор видит виновников глазами, не листая лог.
     */
    private void drawViolatorFrames(DrawContext context, GenericContainerScreen screen,
                                    HandledScreenAccessor acc) {
        if (!ClanScanner.isRunning()) return;

        GenericContainerScreenHandler handler = screen.getScreenHandler();
        int containerSlots = handler.getRows() * 9;

        int guiX = acc.getX();
        int guiY = acc.getY();

        for (int i = 0; i < containerSlots; i++) {
            if (!ClanScanner.isViolatorSlot(i)) continue;

            int sx = ScreenNavigator.getSlotX(guiX, i);
            int sy = ScreenNavigator.getSlotY(guiY, i);

            // Полупрозрачная заливка поверх предмета + яркая рамка 1px
            context.fill(sx, sy, sx + 16, sy + 16, 0x40FF2020);
            context.fill(sx - 1, sy - 1, sx + 17, sy,      0xFFFF4040);
            context.fill(sx - 1, sy + 16, sx + 17, sy + 17, 0xFFFF4040);
            context.fill(sx - 1, sy,      sx,      sy + 16, 0xFFFF4040);
            context.fill(sx + 16, sy,     sx + 17, sy + 16, 0xFFFF4040);
        }
    }

    /**
     * Перехватываем клик — если попал в кнопку, запускаем/останавливаем сканер.
     */
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void onMouseClicked(double mouseX, double mouseY, int button,
                                CallbackInfoReturnable<Boolean> cir) {
        HandledScreen<?> self = (HandledScreen<?>) (Object) this;
        if (!(self instanceof GenericContainerScreen containerScreen)) return;
        if (!ScreenNavigator.isClanMenu(containerScreen)) return;
        if (button != 0) return;

        HandledScreenAccessor acc = (HandledScreenAccessor) self;
        int bx = acc.getX() + acc.getBackgroundWidth() - BTN_W - 2;
        int by = acc.getY() - BTN_H - 2;

        if (mouseX >= bx && mouseX <= bx + BTN_W
         && mouseY >= by && mouseY <= by + BTN_H) {
            ClanScanner.toggle();
            cir.setReturnValue(true); // поглощаем клик, не проваливается в слоты
        }
    }
}
