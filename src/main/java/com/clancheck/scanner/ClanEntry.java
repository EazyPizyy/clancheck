package com.clancheck.scanner;

/**
 * Информация о клане, извлечённая из слота инвентаря.
 *
 * @param clanName   название клана (очищенное от цветовых кодов и суффиксов)
 * @param creator    ник создателя или "неизвестен"
 * @param slotIndex  индекс слота в контейнере
 */
public record ClanEntry(String clanName, String creator, int slotIndex) {
}
