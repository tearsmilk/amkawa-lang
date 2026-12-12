package milk.oculusvisuals.core.ui;

/**
 * Пружинная анимация: значение тянется к цели как груз на пружине с трением. В отличие от экспоненциального Anim
 * у пружины есть скорость, поэтому движение «живое» — ручка переключателя чуть перелетает и мягко садится на место,
 * выделение в боковом меню догоняет курсор с инерцией. Время считается само (по реальным часам), шаг интегрирования
 * фиксированный и мелкий, поэтому поведение одинаковое при любом FPS.
 *
 * Жёсткость задаёт скорость (чем больше — тем быстрее), трение — затухание: при damping ≈ 2·√stiffness колебаний
 * нет совсем, меньше — лёгкий перелёт. Готовые пресеты: {@link #snappy}, {@link #bouncy}, {@link #soft}.
 */
public final class Spring {
    private static final float STEP = 1f / 240f;

    private float value, velocity, target;
    private final float stiffness, damping;
    private long last = System.nanoTime();

    public Spring(float initial, float stiffness, float damping) {
        this.value = initial;
        this.target = initial;
        this.stiffness = stiffness;
        this.damping = damping;
    }

    /** Быстрая, почти без перелёта: выделение, кнопки. */
    public static Spring snappy(float initial) { return new Spring(initial, 420f, 38f); }

    /** С заметным, но коротким перелётом: переключатели, ручки, появление окна. */
    public static Spring bouncy(float initial) { return new Spring(initial, 340f, 22f); }

    /** Мягкая и неторопливая: подсветка при наведении. */
    public static Spring soft(float initial) { return new Spring(initial, 160f, 24f); }

    public Spring to(float t) { target = t; return this; }

    public float target() { return target; }

    /** Текущее значение (продвигает пружину по реальному времени с прошлого вызова). */
    public float get() {
        long now = System.nanoTime();
        float dt = (now - last) / 1e9f;
        last = now;
        return step(dt);
    }

    /** Продвинуть пружину на dt секунд (не больше 0,1 за раз — после паузы окно не «выстреливает»). */
    public float step(float dt) {
        float left = Math.min(0.1f, Math.max(0f, dt));
        while (left > 0f) {
            float h = Math.min(STEP, left);
            velocity += ((target - value) * stiffness - velocity * damping) * h;
            value += velocity * h;
            left -= h;
        }
        if (Math.abs(target - value) < 0.0005f && Math.abs(velocity) < 0.005f) { value = target; velocity = 0f; }
        return value;
    }

    /** Значение без продвижения по времени. */
    public float peek() { return value; }

    public float velocity() { return velocity; }

    public void snap(float v) { value = v; target = v; velocity = 0f; last = System.nanoTime(); }

    /** Толчок: добавить скорость (например, «отдача» при нажатии). */
    public void kick(float v) { velocity += v; }

    public boolean done() { return value == target && velocity == 0f; }
}
