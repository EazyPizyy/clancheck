package com.clancheck.mixin;

import com.clancheck.ClanCheckMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.client.Keyboard;

@Mixin(Keyboard.class)
public class KeyboardMixin {

    @Inject(method = "processF3", at = @At("HEAD"))
    private void onProcessF3(int key, CallbackInfoReturnable<Boolean> cir) {
        // не используется — хоткей обрабатывается через KeyBindingHelper
    }
}
