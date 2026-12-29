package com.clancheck.mixin;

import com.clancheck.ClanScanner;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Миксин, обеспечивающий работу мода в фоне:
 * <ul>
 *   <li>Не ставить паузу при потере фокуса, если идёт скан</li>
 *   <li>Не снижать FPS при потере фокуса / сворачивании во время скана</li>
 * </ul>
 * Рендер продолжается в FBO (off-screen буфер), поэтому скриншоты
 * и тултипы работают даже при свёрнутом окне.
 */
@Mixin(MinecraftClient.class)
public abstract class WindowFocusMixin {

    @Shadow
    public abstract boolean isWindowFocused();

    @Shadow
    private volatile boolean windowFocused;

    /**
     * Не ставить игру на паузу при потере фокуса, если идёт скан.
     * Без этого Minecraft вызывает openPauseMenu() / останавливает тики.
     *
     * Важно: обновляем windowFocused вручную перед cancel(),
     * иначе isWindowFocused() останется true и getFramerateLimit()
     * не поднимет FPS-лимит при потере фокуса.
     */
    @Inject(method = "onWindowFocusChanged", at = @At("HEAD"), cancellable = true)
    private void clancheck$preventPauseOnFocusLost(boolean focused, CallbackInfo ci) {
        if (!focused && ClanScanner.isRunning()) {
            this.windowFocused = false;
            ci.cancel();
        }
    }

    /**
     * Не снижать FPS при потере фокуса / сворачивании, если идёт скан.
     * Minecraft по умолчанию может уронить лимит до минимума,
     * что приводит к зависанию цикла сканирования.
     */
    @Inject(method = "getFramerateLimit", at = @At("RETURN"), cancellable = true)
    private void clancheck$keepFramerateForScan(CallbackInfoReturnable<Integer> cir) {
        if (ClanScanner.isRunning() && !isWindowFocused()) {
            int current = cir.getReturnValue();
            if (current < 30) {
                cir.setReturnValue(30);
            }
        }
    }
}
