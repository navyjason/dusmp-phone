package net.dusmp.phone.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.dusmp.phone.Handset;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Gui.class)
abstract class PhoneHotbarMixin {
    @WrapWithCondition(method="renderItemHotbar",at=@At(value="INVOKE",ordinal=1,
            target="Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lnet/minecraft/resources/ResourceLocation;IIII)V"))
    private boolean dusmp$normalSelection(GuiGraphics graphics,ResourceLocation sprite,int x,int y,int width,int height){
        return !Handset.showing(Minecraft.getInstance().player);
    }
}
