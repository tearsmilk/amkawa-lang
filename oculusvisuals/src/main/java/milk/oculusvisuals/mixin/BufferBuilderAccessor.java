package milk.oculusvisuals.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Доступ к записи своих атрибутов вершины (параметры фигуры для шейдера). */
@Mixin(BufferBuilder.class)
public interface BufferBuilderAccessor {
    @Invoker("beginElement")
    long oculus$beginElement(VertexFormatElement element);
}
