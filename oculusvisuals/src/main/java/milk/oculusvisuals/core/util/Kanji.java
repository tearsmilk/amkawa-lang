package milk.oculusvisuals.core.util;

/** Японская запись чисел для визуальных эффектов (комбо, счётчики). */
public final class Kanji {
    private Kanji() {}

    private static final String[] DIGITS = {"", "一", "二", "三", "四", "五", "六", "七", "八", "九"};

    /** 1 → 一, 10 → 十, 14 → 十四, 37 → 三十七; 0 → 零; от 100 — обычными цифрами. */
    public static String number(int n) {
        if (n <= 0) return "零";
        if (n >= 100) return Integer.toString(n);
        int tens = n / 10, ones = n % 10;
        String head = tens == 0 ? "" : tens == 1 ? "十" : DIGITS[tens] + "十";
        return head + DIGITS[ones];
    }
}
