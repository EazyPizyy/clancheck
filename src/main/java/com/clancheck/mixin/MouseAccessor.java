package com.clancheck.mixin;

import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Аксессор для программного управления координатами мыши.
 * Когда окно не в фокусе, GLFW.glfwSetCursorPos() игнорируется ОС,
 * но Mouse.x/y нужно обновить, чтобы HandledScreen.render() корректно
 * определял focusedSlot и рисовал тултип.
 */
@Mixin(Mouse.class)
public interface MouseAccessor {

    @Accessor("x")
    void setX(double x);

    @Accessor("y")
    void setY(double y);
}
