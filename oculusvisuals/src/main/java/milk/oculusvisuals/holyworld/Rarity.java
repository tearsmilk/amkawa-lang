package milk.oculusvisuals.holyworld;

import java.util.Locale;

/**
 * Редкость события по полю metadata.rare. API отдаёт её в разном виде: «LEGENDARY», «legendary_desert»,
 * «normal_plains», «ship_default», «default», «Обычный» — сводим к уровню, подписи и цвету плашки.
 */
public enum Rarity {
    COMMON("Обычное", 0xFF8E8E96),
    UNCOMMON("Необычное", 0xFF5FB36A),
    RARE("Редкое", 0xFF4F8FE0),
    EPIC("Эпическое", 0xFFA45FE0),
    LEGENDARY("Легендарное", 0xFFE0A93A),
    MYTHIC("Мифическое", 0xFFE05A4F),
    UNKNOWN("", 0xFF8E8E96);

    public final String label;
    public final int color;

    Rarity(String label, int color) { this.label = label; this.color = color; }

    public static Rarity of(String rare) {
        if (rare == null || rare.isBlank()) return UNKNOWN;
        String r = rare.toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (r.contains("myth") || r.contains("миф")) return MYTHIC;
        if (r.contains("legend") || r.contains("легенд")) return LEGENDARY;
        if (r.contains("epic") || r.contains("эпич")) return EPIC;
        if (r.contains("uncommon") || r.contains("необыч")) return UNCOMMON;
        if (r.contains("rare") || r.contains("редк")) return RARE;
        if (r.contains("normal") || r.contains("default") || r.contains("common") || r.contains("обыч")) return COMMON;
        return UNKNOWN;
    }

    /** Подпись для плашки: уровень и, если есть, местность («Легендарное · пустыня»); неизвестное — как есть. */
    public static String label(String rare) {
        Rarity t = of(rare);
        if (t == UNKNOWN) return rare == null ? "" : HwParse.clean(rare);
        String r = rare.toLowerCase(Locale.ROOT);
        String place = r.contains("desert") ? "пустыня" : r.contains("plains") ? "равнины" : r.contains("snow") ? "снега"
                : r.contains("jungle") ? "джунгли" : r.contains("nether") ? "ад" : r.contains("ocean") || r.contains("sea") ? "море"
                : r.contains("forest") ? "лес" : r.contains("mountain") ? "горы" : null;
        return place == null ? t.label : t.label + " · " + place;
    }
}
