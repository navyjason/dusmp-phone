package net.dusmp.phone.mixin;

import net.dusmp.phone.Handset;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerRenderer.class)
abstract class PhoneArmPoseMixin {
    @Inject(method="getArmPose",at=@At("HEAD"),cancellable=true)
    private static void dusmp$heldPhone(AbstractClientPlayer player,InteractionHand hand,CallbackInfoReturnable<HumanoidModel.ArmPose> result){
        if(hand==InteractionHand.MAIN_HAND && Handset.showing(player))result.setReturnValue(HumanoidModel.ArmPose.ITEM);
    }
}
