package milk.oculusvisuals.core.render;

import net.minecraft.world.entity.player.Player;

/** Модуль, который рисует косметику прямо на модели игрока (через {@link CosmeticsLayer}). */
public interface BodyCosmetic {
    /** Надета ли косметика на этого игрока (настройки «себе / друзьям / всем»). */
    boolean wears(Player player);

    /** Отрисовка: поза в {@code ctx.ps()} — модельная система игрока, после неё стек восстанавливается. */
    void submitBody(BodyContext ctx);
}
