package com.clancheck;

import com.clancheck.api.AiClient;
import com.clancheck.api.ImgBBApi;
import com.clancheck.mixin.DrawContextTooltipMixin;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ClanScanner {

    private static final int NEXT_PAGE_SLOT = 50;
    private static final int BATCH_SIZE = 20;

    // Паттерны для парсинга создателя
    private static final List<Pattern> CREATOR_PATTERNS = List.of(
            Pattern.compile("Создатель:\\s*(\\S+)"),
            Pattern.compile("Creator:\\s*(\\S+)"),
            Pattern.compile("Владелец:\\s*(\\S+)"),
            Pattern.compile("Owner:\\s*(\\S+)")
    );

    private static boolean running = false;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Set<String> checkedClans = new HashSet<>();

    public static boolean isRunning() { return running; }

    public static void toggle() {
        if (running) stop(); else start();
    }

    public static void start() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!(client.currentScreen instanceof GenericContainerScreen screen)) {
            sendMessage("§cОткрой меню «Список кланов» перед запуском!");
            return;
        }
        String title = screen.getTitle().getString();
        if (!title.equals("Список кланов")) {
            sendMessage("§cЭто не меню кланов! Заголовок: §f" + title);
            return;
        }
        running = true;
        checkedClans.clear();
        sendMessage("§aClanCheck запущен!");
        EXECUTOR.submit(ClanScanner::scanLoop);
    }

    public static void stop() {
        running = false;
        sendMessage("§eClanCheck остановлен.");
    }

    private static void scanLoop() {
        MinecraftClient client = MinecraftClient.getInstance();

        while (running) {
            if (!(client.currentScreen instanceof GenericContainerScreen screen)) {
                running = false;
                sendMessage("§eClanCheck остановлен: меню закрыто.");
                break;
            }

            List<ClanEntry> entries = extractClanEntries(screen);
            sendMessage("§7[DEBUG] Найдено кланов на странице: §f" + entries.size());

            if (entries.isEmpty()) {
                sendMessage("§e[DEBUG] Кланов не найдено, жду...");
                sleep(1000);
                continue;
            }

            // Фильтруем уже проверенные
            List<ClanEntry> toCheck = new ArrayList<>();
            for (ClanEntry e : entries) {
                if (!checkedClans.contains(e.clanName.toLowerCase())) {
                    toCheck.add(e);
                    checkedClans.add(e.clanName.toLowerCase());
                }
            }

            if (toCheck.isEmpty()) {
                sendMessage("§7Все кланы на этой странице уже проверены, листаю...");
            } else {
                // Пакетная проверка
                List<List<ClanEntry>> batches = partition(toCheck, BATCH_SIZE);

                for (List<ClanEntry> batch : batches) {
                    if (!running) break;

                    List<String> names = batch.stream().map(e -> e.clanName).toList();
                    sendMessage("§7Отправляю §f" + names.size() + " §7кланов на проверку...");

                    List<AiClient.ViolationResult> violations = AiClient.checkBatch(names);

                    if (violations.isEmpty()) {
                        sendMessage("§a✔ Нарушений не найдено.");
                    } else {
                        sendMessage("§c[!] Нарушений: §f" + violations.size());
                    }

                    for (AiClient.ViolationResult viol : violations) {
                        if (!running) break;

                        ClanEntry entry = batch.stream()
                                .filter(e -> e.clanName.equalsIgnoreCase(viol.name))
                                .findFirst().orElse(null);

                        if (entry == null) {
                            entry = batch.stream()
                                    .filter(e -> e.clanName.toLowerCase().contains(viol.name.toLowerCase())
                                            || viol.name.toLowerCase().contains(e.clanName.toLowerCase()))
                                    .findFirst().orElse(null);
                        }

                        String creator   = (entry != null && !entry.creator.isEmpty()) ? entry.creator : "неизвестен";
                        int    slotIndex = entry != null ? entry.slotIndex : -1;

                        sendMessage("§c  [!] §f" + viol.name + " §c(создатель: §f" + creator + "§c) — " + viol.reason);

                        String screenshotUrl = "[скриншот не загружен]";

                        if (slotIndex >= 0) {
                            // Вычисляем координаты слота (GUI-координаты, фолбэк для обрезки)
                            var accessor = (com.clancheck.mixin.HandledScreenAccessor) screen;
                            int col = slotIndex % 9;
                            int row = slotIndex / 9;

                            int slotX = accessor.getX() + 8 + col * 18 + 9;
                            int slotY = accessor.getY() + 18 + row * 18 + 9;

                            DrawContextTooltipMixin.clear();
                            hoverSlot(client, screen, slotIndex);
                            sleep(450); // Костыльная задержка на рендер тултипа

                            File screenshot = takeScreenshot(client);
                            if (screenshot != null) {
                                // Режем картинку строго по границам тултипа
                                File cropped = cropScreenshot(screenshot, slotX, slotY);

                                sendMessage("§7  Загружаю на ImgBB...");
                                // Отправляем уже обрезанную пикчу и передаем ник
                                String url = ImgBBApi.uploadScreenshot(cropped, viol.name);

                                if (url != null) {
                                    screenshotUrl = url;
                                    sendMessage("§a  Загружено: §f" + url);
                                } else {
                                    screenshotUrl = cropped.getAbsolutePath();
                                    sendMessage("§e  ImgBB недоступен: §f" + cropped.getName());
                                }
                            } else {
                                sendMessage("§e  Скриншот не создан!");
                            }
                        }

                        LogManager.logViolation(viol.name, creator, screenshotUrl, viol.reason);
                        sendMessage("§7  Записано в лог.");
                    }
                }
            }

            if (!running) break;

            sendMessage("§7Переход на следующую страницу...");
            clickSlot(client, screen, NEXT_PAGE_SLOT);
            sleep(1000);
        }
    }

    // ── Обрезка скриншота ────────────────────────────────────────────────────

    private static File cropScreenshot(File original, int slotX, int slotY) {
        try {
            BufferedImage img = ImageIO.read(original);
            int width = img.getWidth();
            int height = img.getHeight();

            MinecraftClient client = MinecraftClient.getInstance();
            double scaleX = (double) width  / client.getWindow().getScaledWidth();
            double scaleY = (double) height / client.getWindow().getScaledHeight();

            int startX;
            int startY;
            int cropW;
            int cropH;

            DrawContextTooltipMixin.TooltipRect rect = DrawContextTooltipMixin.getLastRect();
            if (rect != null && rect.width > 0 && rect.height > 0) {
                // Рамка тултипа = контент + 8px (по 4px с каждой стороны), + отступ
                int margin = 8;
                int x1 = rect.x - margin;
                int y1 = rect.y - margin;
                int x2 = rect.x + rect.width  + 8 + margin;
                int y2 = rect.y + rect.height + 8 + margin;

                startX = (int) Math.floor(x1 * scaleX);
                startY = (int) Math.floor(y1 * scaleY);
                cropW  = (int) Math.ceil(x2 * scaleX) - startX;
                cropH  = (int) Math.ceil(y2 * scaleY) - startY;
            } else {
                // Фолбэк: крупный кроп вокруг слота, если миксин не записал прямоугольник
                startX = (int) (slotX * scaleX) - 70;
                startY = (int) (slotY * scaleY) - 400;
                cropW = 520;
                cropH = 620;
            }

            if (startX < 0) { cropW += startX; startX = 0; }
            if (startY < 0) { cropH += startY; startY = 0; }
            if (startX + cropW > width)  cropW = width  - startX;
            if (startY + cropH > height) cropH = height - startY;

            if (cropW <= 0 || cropH <= 0) return original;

            BufferedImage cropped = img.getSubimage(startX, startY, cropW, cropH);

            File croppedFile = new File(original.getParent(), "cropped_" + original.getName());
            ImageIO.write(cropped, "png", croppedFile);

            original.delete();
            return croppedFile;
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка обрезки: " + e.getMessage());
            return original;
        }
    }

    // ── Извлечение кланов ────────────────────────────────────────────────────

    private static List<ClanEntry> extractClanEntries(GenericContainerScreen screen) {
        List<ClanEntry> result = new ArrayList<>();
        GenericContainerScreenHandler handler = screen.getScreenHandler();
        int containerSlots = handler.getRows() * 9;

        for (int i = 0; i < containerSlots; i++) {
            Slot slot = handler.slots.get(i);
            ItemStack stack = slot.getStack();
            if (stack.isEmpty() || stack.getItem() != Items.PLAYER_HEAD) continue;

            String displayName = stack.hasCustomName() ? stack.getName().getString() : null;
            List<String> lore  = getLore(stack);

            String clanName = parseClanName(displayName);
            String creator  = parseCreator(lore, displayName);

            if (clanName != null && !clanName.isEmpty()) {
                if (creator == null || creator.isEmpty()) {
                    creator = "неизвестен";
                }
                result.add(new ClanEntry(clanName, creator, i));
            }
        }
        return result;
    }

    private static String parseClanName(String displayName) {
        if (displayName == null || displayName.isBlank()) return null;
        int pipeIdx = displayName.indexOf('|');
        String name = (pipeIdx > 0) ? displayName.substring(0, pipeIdx).trim() : displayName.trim();
        return name.isEmpty() ? null : name;
    }

    private static String parseCreator(List<String> lore, String displayName) {
        for (String line : lore) {
            for (Pattern p : CREATOR_PATTERNS) {
                Matcher m = p.matcher(line);
                if (m.find()) return m.group(1).trim();
            }
        }
        if (displayName != null) {
            for (Pattern p : CREATOR_PATTERNS) {
                Matcher m = p.matcher(displayName);
                if (m.find()) return m.group(1).trim();
            }
        }
        return null;
    }

    private static List<String> getLore(ItemStack stack) {
        List<String> lines = new ArrayList<>();
        NbtCompound nbt = stack.getNbt();
        if (nbt == null) return lines;

        if (nbt.contains("display")) {
            NbtCompound display = nbt.getCompound("display");
            if (display.contains("Lore")) {
                NbtList loreNbt = display.getList("Lore", 8);
                for (int i = 0; i < loreNbt.size(); i++) {
                    String raw = loreNbt.getString(i);
                    try {
                        Text text = Text.Serializer.fromJson(raw);
                        if (text != null) {
                            lines.add(text.getString());
                            continue;
                        }
                    } catch (Exception ignored) {}
                    lines.add(raw.replace("\"", "").trim());
                }
            }
        }

        if (nbt.contains("PublicBukkitValues")) {
            NbtCompound pbv = nbt.getCompound("PublicBukkitValues");
            for (String key : pbv.getKeys()) {
                String val = pbv.getString(key);
                if (!val.isEmpty()) lines.add(key + ": " + val);
            }
        }

        return lines;
    }

    // ── Hover курсора на слот ────────────────────────────────────────────────

    private static void hoverSlot(MinecraftClient client, GenericContainerScreen screen, int slotIndex) {
        client.execute(() -> {
            try {
                var accessor = (com.clancheck.mixin.HandledScreenAccessor) screen;
                int guiX = accessor.getX();
                int guiY = accessor.getY();

                int col = slotIndex % 9;
                int row = slotIndex / 9;
                int slotScreenX = guiX + 8  + col * 18 + 9;
                int slotScreenY = guiY + 18 + row * 18 + 9;

                double scale  = client.getWindow().getScaleFactor();
                long   handle = client.getWindow().getHandle();
                org.lwjgl.glfw.GLFW.glfwSetCursorPos(handle, slotScreenX * scale, slotScreenY * scale);
            } catch (Exception e) {
                System.err.println("[ClanCheck] Hover ошибка: " + e.getMessage());
            }
        });
    }

    // ── Скриншот ─────────────────────────────────────────────────────────────

    private static File takeScreenshot(MinecraftClient client) {
        try {
            File screenshotsDir = new File(client.runDirectory, "screenshots");
            screenshotsDir.mkdirs();
            String fileName = "clancheck-" + System.currentTimeMillis() + ".png";

            client.execute(() ->
                    net.minecraft.client.util.ScreenshotRecorder.saveScreenshot(
                            client.runDirectory, fileName,
                            client.getFramebuffer(), (text) -> {}
                    )
            );

            sleep(600);

            File[] files = screenshotsDir.listFiles(
                    (dir, name) -> name.startsWith("clancheck-") && name.endsWith(".png"));
            if (files != null && files.length > 0) {
                Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
                return files[0];
            }
            return null;
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка скриншота: " + e.getMessage());
            return null;
        }
    }

    // ── Клик по слоту ────────────────────────────────────────────────────────

    private static void clickSlot(MinecraftClient client, GenericContainerScreen screen, int slot) {
        client.execute(() -> {
            GenericContainerScreenHandler handler = screen.getScreenHandler();
            if (slot < handler.slots.size()) {
                client.interactionManager.clickSlot(
                        handler.syncId, slot, 0,
                        net.minecraft.screen.slot.SlotActionType.PICKUP,
                        client.player);
            }
        });
    }

    // ── Утилиты ──────────────────────────────────────────────────────────────

    private static <T> List<List<T>> partition(List<T> list, int size) {
        List<List<T>> parts = new ArrayList<>();
        for (int i = 0; i < list.size(); i += size)
            parts.add(list.subList(i, Math.min(i + size, list.size())));
        return parts;
    }

    private static void sendMessage(String msg) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.player != null)
                client.player.sendMessage(Text.literal(msg), false);
        });
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    public static class ClanEntry {
        public final String clanName;
        public final String creator;
        public final int    slotIndex;

        ClanEntry(String clanName, String creator, int slotIndex) {
            this.clanName  = clanName;
            this.creator   = creator;
            this.slotIndex = slotIndex;
        }
    }
}