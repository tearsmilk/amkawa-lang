package milk.oculusvisuals.core.ui;

/**
 * Редактируемая строка с курсором: вставка в позицию курсора, Backspace / Delete, стрелки, Home / End,
 * удаление слова (Ctrl+Backspace), вставка из буфера. Только логика без отрисовки и без Minecraft —
 * поэтому её проверяют обычные тесты. Поля ввода меню и строка ссылки музыки рисуют курсор по {@link #cursor()}.
 */
public final class TextEdit {
    private final int max;
    private String text = "";
    private int cursor;
    /** Момент последней правки или движения курсора: курсор не мигает, пока по нему работают. */
    private long touched;

    public TextEdit(int max) { this.max = Math.max(1, max); }

    public String text() { return text; }

    public int cursor() { return cursor; }

    public int max() { return max; }

    public boolean isEmpty() { return text.isEmpty(); }

    /** Задать текст целиком (курсор — в конец). */
    public void set(String s) {
        text = s == null ? "" : s.length() > max ? s.substring(0, max) : s;
        cursor = text.length();
    }

    public void clear() { set(""); }

    public void setCursor(int c) { cursor = Math.max(0, Math.min(text.length(), c)); touch(); }

    /** Вставить строку в позицию курсора (лишнее сверх max обрезается, переводы строк убираются). */
    public boolean insert(String s) {
        if (s == null || s.isEmpty()) return false;
        s = s.replaceAll("[\\r\\n\\t]", "");
        int room = max - text.length();
        if (room <= 0 || s.isEmpty()) return false;
        if (s.length() > room) s = s.substring(0, room);
        text = text.substring(0, cursor) + s + text.substring(cursor);
        cursor += s.length();
        touch();
        return true;
    }

    public boolean backspace(boolean word) {
        if (cursor == 0) return false;
        int from = word ? wordLeft() : cursor - 1;
        text = text.substring(0, from) + text.substring(cursor);
        cursor = from;
        touch();
        return true;
    }

    public boolean delete(boolean word) {
        if (cursor >= text.length()) return false;
        int to = word ? wordRight() : cursor + 1;
        text = text.substring(0, cursor) + text.substring(to);
        touch();
        return true;
    }

    public void left(boolean word) { setCursor(word ? wordLeft() : cursor - 1); }

    public void right(boolean word) { setCursor(word ? wordRight() : cursor + 1); }

    public void home() { setCursor(0); }

    public void end() { setCursor(text.length()); }

    private int wordLeft() {
        int i = cursor;
        while (i > 0 && Character.isWhitespace(text.charAt(i - 1))) i--;
        while (i > 0 && !Character.isWhitespace(text.charAt(i - 1))) i--;
        return i;
    }

    private int wordRight() {
        int i = cursor, n = text.length();
        while (i < n && Character.isWhitespace(text.charAt(i))) i++;
        while (i < n && !Character.isWhitespace(text.charAt(i))) i++;
        return i;
    }

    private void touch() { touched = System.currentTimeMillis(); }

    /** Прозрачность курсора 0..1: плавное мигание, сразу после ввода — горит. */
    public float caretAlpha() {
        long t = System.currentTimeMillis() - touched;
        if (t < 500) return 1f;
        double ph = (t - 500) / 1000.0 * Math.PI * 2;
        return (float) (0.5 + 0.5 * Math.cos(ph));
    }
}
