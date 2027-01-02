package milk.oculusvisuals.core.util;

/** Доп. поля состояния рендера предмета-сущности (добавляются миксином): лежит ли на земле и стабильный поворот. */
public interface ItemPhysicsState {
    boolean oculusvisuals$onGround();
    void oculusvisuals$setOnGround(boolean v);
    float oculusvisuals$yaw();
    void oculusvisuals$setYaw(float v);
}
