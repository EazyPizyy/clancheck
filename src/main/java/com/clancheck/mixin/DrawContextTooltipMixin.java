package com.clancheck.mixin;

import com.clancheck.util.TooltipRectHolder;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.TooltipComponent;
import net.minecraft.client.gui.tooltip.TooltipPositioner;
import org.joml.Vector2ic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(DrawContext.class)
public abstract class DrawContextTooltipMixin {

    @Shadow
    public abstract int getScaledWindowWidth();

    @Shadow
    public abstract int getScaledWindowHeight();

    @Inject(
            method = "drawTooltip(Lnet/minecraft/client/font/TextRenderer;Ljava/util/List;IILnet/minecraft/client/gui/tooltip/TooltipPositioner;)V",
            at = @At("HEAD")
    )
    private void onDrawTooltip(TextRenderer textRenderer, List<TooltipComponent> components,
                               int x, int y, TooltipPositioner positioner, CallbackInfo ci) {
        if (components.isEmpty()) return;

        int width = 0;
        int height = components.size() == 1 ? -2 : 0;
        for (int i = 0; i < components.size(); i++) {
            TooltipComponent component = components.get(i);
            int w = component.getWidth(textRenderer);
            if (w > width) width = w;
            height += component.getHeight();
            if (i == 0 && components.size() > 1) {
                height += 2;
            }
        }

        Vector2ic pos = positioner.getPosition(getScaledWindowWidth(), getScaledWindowHeight(), x, y, width, height);
        TooltipRectHolder.set(pos.x(), pos.y(), width, height);
    }
}
