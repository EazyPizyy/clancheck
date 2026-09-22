package com.clancheck.scanner;

import com.clancheck.mixin.HandledScreenAccessor;
import com.clancheck.mixin.MouseAccessor;
import com.clancheck.util.TooltipRectHolder;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.GenericContainerScreenHandler;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Утилита навигации по инвентарю и расчета экранных координат.
 */
public final class ScreenNavigator {

    public static final String CLAN_MENU_TITLE = "Список кланов";
    public static final int FALLBACK_NEXT_PAGE_SLOT = 50;

    private static final List<String> NEXT_PAGE_WORDS =
            List.of("далее", "дальше", "следующая", "следующ", "next", "вперёд", "вперед", "»");
    private static final List<String> BACK_PAGE_WORDS =
            List.of("назад", "предыдущ", "back", "prev", "«");

    private ScreenNavigator() {}

    /**
     * Проверяет, является ли открытое окно меню «Список кланов».
     */
    public static boolean isClanMenu(GenericContainerScreen screen) {
        if (screen == null) return false;
        String title = ClanItemParser.stripFormatting(screen.getTitle().getString()).trim();
        return title.equalsIgnoreCase(CLAN_MENU_TITLE);
    }

    /**
     * Координата X верхнего левого угла слота в координатах GUI с использованием фактического Slot.
     */
    public static int getSlotX(GenericContainerScreen screen, int slotIndex) {
        HandledScreenAccessor accessor = (HandledScreenAccessor) screen;
        GenericContainerScreenHandler handler = screen.getScreenHandler();
        if (slotIndex >= 0 && slotIndex < handler.slots.size()) {
            return accessor.getX() + handler.slots.get(slotIndex).x;
        }
        return accessor.getX() + 8 + (slotIndex % 9) * 18;
    }

    /**
     * Координата Y верхнего левого угла слота в координатах GUI с использованием фактического Slot.
     */
    public static int getSlotY(GenericContainerScreen screen, int slotIndex) {
        HandledScreenAccessor accessor = (HandledScreenAccessor) screen;
        GenericContainerScreenHandler handler = screen.getScreenHandler();
        if (slotIndex >= 0 && slotIndex < handler.slots.size()) {
            return accessor.getY() + handler.slots.get(slotIndex).y;
        }
        return accessor.getY() + 18 + (slotIndex / 9) * 18;
    }

    /**
     * Точный центр слота по X.
     */
    public static int getSlotCenterX(GenericContainerScreen screen, int slotIndex) {
        return getSlotX(screen, slotIndex) + 8;
    }

    /**
     * Точный центр слота по Y.
     */
    public static int getSlotCenterY(GenericContainerScreen screen, int slotIndex) {
        return getSlotY(screen, slotIndex) + 8;
    }

    /**
     * Координата X верхнего левого угла слота в координатах GUI.
     */
    public static int getSlotX(int guiX, int slotIndex) {
        return guiX + 8 + (slotIndex % 9) * 18;
    }

    /**
     * Координата Y верхнего левого угла слота в координатах GUI.
     */
    public static int getSlotY(int guiY, int slotIndex) {
        return guiY + 18 + (slotIndex / 9) * 18;
    }

    /**
     * Координата X центра слота в координатах GUI.
     */
    public static int getSlotCenterX(int guiX, int slotIndex) {
        return getSlotX(guiX, slotIndex) + 9;
    }

    /**
     * Координата Y центра слота в координатах GUI.
     */
    public static int getSlotCenterY(int guiY, int slotIndex) {
        return getSlotY(guiY, slotIndex) + 9;
    }

    /**
     * Ищет кнопку перехода на следующую страницу по названию предмета.
     *
     * @return индекс слота или -1, если кнопки нет
     */
    public static int findNextPageSlot(MinecraftClient client, GenericContainerScreen screen) {
        CompletableFuture<Integer> future = new CompletableFuture<>();
        client.execute(() -> {
            try {
                future.complete(findNextPageSlotOnClient(screen));
            } catch (Exception e) {
                future.complete(-1);
            }
        });
        try {
            return future.get(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            return -1;
        }
    }

    private static int findNextPageSlotOnClient(GenericContainerScreen screen) {
        GenericContainerScreenHandler handler = screen.getScreenHandler();
        int containerSlots = handler.getRows() * 9;

        for (int i = 0; i < containerSlots; i++) {
            ItemStack stack = handler.slots.get(i).getStack();
            if (stack.isEmpty() || !stack.hasCustomName()) continue;
            String name = ClanItemParser.stripFormatting(stack.getName().getString()).toLowerCase().trim();
            if (name.isBlank()) continue;
            if (containsAny(name, BACK_PAGE_WORDS)) continue;
            if (containsAny(name, NEXT_PAGE_WORDS)) return i;
        }

        // Фолбэк: прежний слот 50, если там вообще что-то лежит
        if (containerSlots > FALLBACK_NEXT_PAGE_SLOT
                && !handler.slots.get(FALLBACK_NEXT_PAGE_SLOT).getStack().isEmpty()) {
            return FALLBACK_NEXT_PAGE_SLOT;
        }
        return -1;
    }

    private static boolean containsAny(String haystack, List<String> needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    /**
     * Наведение курсора мыши на слот и сброс рамки тултипа.
     * Использует двойной подход: GLFW cursor (для фокуса) + программный Mouse.x/y (для фона).
     */
    public static void hoverSlot(MinecraftClient client, GenericContainerScreen screen, int slotIndex) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        client.execute(() -> {
            try {
                TooltipRectHolder.clear();
                int slotScreenX = getSlotCenterX(screen, slotIndex);
                int slotScreenY = getSlotCenterY(screen, slotIndex);

                double scale = client.getWindow().getScaleFactor();
                double rawX = slotScreenX * scale;
                double rawY = slotScreenY * scale;

                // 1. Физический курсор (работает когда окно в фокусе)
                long handle = client.getWindow().getHandle();
                GLFW.glfwSetCursorPos(handle, rawX, rawY);

                // 2. Программная позиция мыши — работает всегда, даже в фоне.
                //    Без этого HandledScreen.render() не обновит focusedSlot
                //    при потере фокуса (GLFW не шлёт события курсора).
                ((MouseAccessor) client.mouse).setX(rawX);
                ((MouseAccessor) client.mouse).setY(rawY);
            } catch (Exception e) {
                System.err.println("[ClanCheck] Ошибка перемещения курсора: " + e.getMessage());
            } finally {
                done.complete(null);
            }
        });
        try {
            done.get(1, TimeUnit.SECONDS);
        } catch (Exception ignored) {}
    }

    /**
     * Клик по слоту в инвентаре на клиентском потоке.
     */
    public static void clickSlot(MinecraftClient client, GenericContainerScreen screen, int slot) {
        client.execute(() -> {
            GenericContainerScreenHandler handler = screen.getScreenHandler();
            if (slot < handler.slots.size() && client.interactionManager != null && client.player != null) {
                client.interactionManager.clickSlot(
                        handler.syncId, slot, 0,
                        net.minecraft.screen.slot.SlotActionType.PICKUP,
                        client.player);
            }
        });
    }

    /**
     * Проверяет, свёрнуто ли окно Minecraft (iconified / minimized).
     * При свёрнутом окне FBO может не обновляться, таймауты увеличиваются.
     */
    public static boolean isWindowIconified() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return GLFW.glfwGetWindowAttrib(mc.getWindow().getHandle(), GLFW.GLFW_ICONIFIED) == GLFW.GLFW_TRUE;
    }
}
