package com.clancheck.scanner;

import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Утилита извлечения и парсинга информации о кланах из предметов инвентаря.
 */
public final class ClanItemParser {

    private static final List<Pattern> CREATOR_PATTERNS = List.of(
            Pattern.compile("(?i)Создатель:\\s*(\\S+)"),
            Pattern.compile("(?i)Creator:\\s*(\\S+)"),
            Pattern.compile("(?i)Владелец:\\s*(\\S+)"),
            Pattern.compile("(?i)Owner:\\s*(\\S+)")
    );

    private static final Pattern FORMATTING_PATTERN = Pattern.compile("§[0-9a-fk-orA-FK-OR]");

    private ClanItemParser() {}

    /**
     * Извлекает список кланов со страницы текущего открытого контейнера.
     * Должно вызываться на клиентском потоке.
     */
    public static List<ClanEntry> extractClanEntries(GenericContainerScreen screen) {
        List<ClanEntry> result = new ArrayList<>();
        GenericContainerScreenHandler handler = screen.getScreenHandler();
        int containerSlots = handler.getRows() * 9;

        for (int i = 0; i < containerSlots; i++) {
            Slot slot = handler.slots.get(i);
            ItemStack stack = slot.getStack();
            if (stack.isEmpty() || stack.getItem() != Items.PLAYER_HEAD) continue;

            String displayName = stack.hasCustomName() ? stack.getName().getString() : null;
            List<String> lore = getLore(stack);

            String clanName = parseClanName(displayName);
            String creator = parseCreator(lore, displayName);

            if (clanName != null && !clanName.isEmpty()) {
                if (creator == null || creator.isEmpty()) {
                    creator = "неизвестен";
                }
                result.add(new ClanEntry(clanName, creator, i));
            }
        }
        return result;
    }

    /**
     * Очищает название клана от суффиксов, разделителей и цветов.
     */
    public static String parseClanName(String displayName) {
        if (displayName == null || displayName.isBlank()) return null;
        String clean = stripFormatting(displayName).trim();
        int pipeIdx = clean.indexOf('|');
        String name = (pipeIdx > 0) ? clean.substring(0, pipeIdx).trim() : clean.trim();
        return name.isEmpty() ? null : name;
    }

    /**
     * Ищет создателя клана в Lore или имени предмета.
     */
    public static String parseCreator(List<String> lore, String displayName) {
        if (lore != null) {
            for (String line : lore) {
                String cleanLine = stripFormatting(line);
                for (Pattern p : CREATOR_PATTERNS) {
                    Matcher m = p.matcher(cleanLine);
                    if (m.find()) return stripFormatting(m.group(1)).trim();
                }
            }
        }
        if (displayName != null) {
            String cleanDisplay = stripFormatting(displayName);
            for (Pattern p : CREATOR_PATTERNS) {
                Matcher m = p.matcher(cleanDisplay);
                if (m.find()) return stripFormatting(m.group(1)).trim();
            }
        }
        return null;
    }

    /**
     * Считывает строки Lore и PublicBukkitValues из NBT предмета.
     */
    public static List<String> getLore(ItemStack stack) {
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

    /**
     * Удаляет Minecraft цветовые коды форматирования (например, §a, §l).
     */
    public static String stripFormatting(String text) {
        if (text == null) return "";
        return FORMATTING_PATTERN.matcher(text).replaceAll("");
    }
}
