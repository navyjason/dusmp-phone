package net.dusmp.phone.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.dusmp.phone.HandsetScale;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MouseHandler.class)
abstract class PhoneScaleMouseMixin {
    @ModifyExpressionValue(method={"onPress","onScroll","handleAccumulatedMovement"},
        at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/platform/Window;getGuiScaledWidth()I"))
    private int phoneMouseWidth(int original) { return HandsetScale.mouseWidth(original); }

    @ModifyExpressionValue(method={"onPress","onScroll","handleAccumulatedMovement"},
        at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/platform/Window;getGuiScaledHeight()I"))
    private int phoneMouseHeight(int original) { return HandsetScale.mouseHeight(original); }
}
