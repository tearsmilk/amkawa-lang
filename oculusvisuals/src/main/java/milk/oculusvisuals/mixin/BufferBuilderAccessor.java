package milk.oculusvisuals.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Доступ к записи своих атрибутов вершины (параметры фигуры для шейдера). В 26.x BufferBuilder знает только
 * стандартные атрибуты, поэтому свои пишем сами: адрес текущей вершины + смещение атрибута из формата.
 */
@Mixin(BufferBuilder.class)
public interface BufferBuilderAccessor {
    @Accessor("vertexPointer")
    long oculus$vertexPointer();

    @Accessor("format")
    VertexFormat oculus$format();
}
