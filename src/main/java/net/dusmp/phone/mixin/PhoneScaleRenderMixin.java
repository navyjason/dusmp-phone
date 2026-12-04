package net.dusmp.phone.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.dusmp.phone.HandsetScale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value=ClientHooks.class,remap=false)
abstract class PhoneScaleRenderMixin {
    @WrapMethod(method="drawScreenInternal")
    private static void drawHandset(Screen screen, GuiGraphics graphics, int mouseX, int mouseY,
                                    float partialTick, Operation<Void> draw) {
        var window = Minecraft.getInstance().getWindow();
        double base = window.getGuiScale();
        double scale = HandsetScale.scale(screen,window);
        if (scale == base) {
            draw.call(screen,graphics,mouseX,mouseY,partialTick);
            return;
        }
        float factor = (float)(scale / base);
        // Scissor rectangles use Window's scale directly. Vertices use the existing HUD projection.
        graphics.pose().pushPose();
        try {
            window.setGuiScale(scale);
            graphics.pose().scale(factor,factor,1);
            draw.call(screen,graphics,(int)Math.floor(mouseX/factor),(int)Math.floor(mouseY/factor),partialTick);
        } finally {
            window.setGuiScale(base);
            graphics.pose().popPose();
        }
    }
}
