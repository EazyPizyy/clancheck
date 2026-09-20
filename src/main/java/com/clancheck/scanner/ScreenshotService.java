package com.clancheck.scanner;

import com.clancheck.ChatUtil;
import com.clancheck.mixin.HandledScreenAccessor;
import com.clancheck.util.TooltipRectHolder;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.screen.slot.Slot;

import java.io.File;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Сервис захвата кадра, ожидания тултипа и быстрого нативного кропа пикселей.
 */
public final class ScreenshotService {

    /** Рамка тултипа — ровно 4px с каждой стороны (см. TooltipBackgroundRenderer). */
    private static final int TOOLTIP_FRAME = 4;
    /** Одинаковый запас вокруг рамки, чтобы кроп был симметричным. */
    private static final int CROP_MARGIN = 4;

    private ScreenshotService() {}

    /**
     * Запись кадра и геометрии тултипа, снятых в одном тике клиента.
     */
    public record Capture(NativeImage image, TooltipRectHolder.TooltipRect rect, double scale) {}

    /**
     * Ждёт, пока целевой слот сфокусируется и тултип отрисуется в буфере.
     */
    public static void waitForTooltip(MinecraftClient client, GenericContainerScreen screen, int slotIndex, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        Slot targetSlot = (screen != null && slotIndex >= 0 && slotIndex < screen.getScreenHandler().slots.size())
                ? screen.getScreenHandler().slots.get(slotIndex) : null;

        while (System.currentTimeMillis() < deadline) {
            CompletableFuture<Boolean> check = new CompletableFuture<>();
            client.execute(() -> {
                try {
                    HandledScreenAccessor acc = (HandledScreenAccessor) screen;
                    Slot focused = acc.getFocusedSlot();
                    boolean slotOk = (targetSlot == null) ? (focused != null) : (focused == targetSlot);
                    boolean rectOk = TooltipRectHolder.getLastRect() != null;
                    check.complete(slotOk && rectOk);
                } catch (Exception e) {
                    check.complete(false);
                }
            });

            boolean ready = false;
            try {
                ready = check.get(200, TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {}

            if (ready) {
                // Дожидаемся полной прорисовки кадра
                sleep(120);
                return;
            }
            sleep(40);
        }
    }

    public static void waitForTooltip(long timeoutMs) {
        sleep(Math.min(200, timeoutMs));
    }

    /**
     * Снимает текущий фреймбуфер на клиентском потоке.
     */
    public static Capture takeScreenshot(MinecraftClient client) {
        CompletableFuture<Capture> done = new CompletableFuture<>();

        client.execute(() -> {
            try {
                NativeImage image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer());
                done.complete(new Capture(
                        image,
                        TooltipRectHolder.getLastRect(),
                        client.getWindow().getScaleFactor()
                ));
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });

        try {
            return done.get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка создания скриншота: " + e.getMessage());
            return null;
        }
    }

    /**
     * Вырезает область тултипа из кадра с использованием нативного блочного копирования.
     * Не вызывает просадки FPS, в отличие от попиксельного setColor/getColor.
     */
    public static File saveCrop(Capture cap, int slotX, int slotY, File dir) {
        String base = "clancheck-" + System.currentTimeMillis() + ".png";
        NativeImage img = cap.image();
        try {
            int width  = img.getWidth();
            int height = img.getHeight();
            double scale = cap.scale();
            TooltipRectHolder.TooltipRect rect = cap.rect();

            int startX;
            int startY;
            int cropW;
            int cropH;

            if (rect != null && rect.width > 0 && rect.height > 0) {
                int pad = TOOLTIP_FRAME + CROP_MARGIN;
                startX = (int) Math.floor((rect.x - pad) * scale);
                startY = (int) Math.floor((rect.y - pad) * scale);
                cropW  = (int) Math.ceil((rect.x + rect.width  + pad) * scale) - startX;
                cropH  = (int) Math.ceil((rect.y + rect.height + pad) * scale) - startY;
            } else {
                ChatUtil.send("§e  Тултип не отрисовался — режу приблизительно по слоту.");
                startX = (int) ((slotX - 70) * scale);
                startY = (int) ((slotY - 400) * scale);
                cropW = (int) (520 * scale);
                cropH = (int) (620 * scale);
            }

            if (startX < 0) { cropW += startX; startX = 0; }
            if (startY < 0) { cropH += startY; startY = 0; }
            if (startX + cropW > width)  cropW = width  - startX;
            if (startY + cropH > height) cropH = height - startY;

            if (cropW > 0 && cropH > 0 && startX < width && startY < height) {
                try (NativeImage crop = new NativeImage(NativeImage.Format.RGBA, cropW, cropH, false)) {
                    // Копируем область из полноэкранного кадра (img) в выделенный буфер (crop)
                    img.copyRect(crop, startX, startY, 0, 0, cropW, cropH, false, false);
                    File cropFile = new File(dir, "cropped_" + base);
                    crop.writeTo(cropFile);
                    return cropFile;
                } catch (Exception e) {
                    ChatUtil.send("§e  Нативный кроп не удался — сохраняю полный кадр: §f" + e.getMessage());
                }
            } else {
                ChatUtil.send("§e  Кроп вышел за пределы кадра — сохраняю полный кадр.");
            }

            File full = new File(dir, base);
            img.writeTo(full);
            return full;
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка сохранения кропа: " + e.getMessage());
            ChatUtil.send("§e  Ошибка обрезки — скриншот не сохранён: §f" + e.getMessage());
            return null;
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
