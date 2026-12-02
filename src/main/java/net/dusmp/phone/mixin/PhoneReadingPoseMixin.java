package net.dusmp.phone.mixin;

import java.util.WeakHashMap;
import net.dusmp.phone.Handset;
import net.dusmp.phone.PlayerPreview;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
abstract class PhoneReadingPoseMixin {
    @Unique private static final WeakHashMap<LivingEntity, float[]> dusmp$progress = new WeakHashMap<>();

    @Inject(method="setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at=@At("TAIL"))
    private void dusmp$readHandset(LivingEntity player, float stride, float speed, float age, float yaw,
                                    float pitch, CallbackInfo ci) {
        if (PlayerPreview.poseForInventory((PlayerModel<?>)(Object)this, player)) return;
        boolean held = Handset.showing(player) && !player.isSwimming() && !player.isFallFlying() && !player.isSleeping();
        float[] state = dusmp$progress.get(player);
        if (!held && state == null) return;
        if (state == null) {
            state = new float[]{age - 1, 0};
            dusmp$progress.put(player, state);
        }
        float step = Mth.clamp(age - state[0], 0, 5) / 5;
        float weight = Mth.approach(state[1], held ? 1 : 0, step);
        state[0] = age;
        state[1] = weight;
        if (weight == 0) { dusmp$progress.remove(player); return; }
        var model = (PlayerModel<?>)(Object)this;
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        var arm = right ? model.rightArm : model.leftArm;
        var support = right ? model.leftArm : model.rightArm;
        float side = right ? 1 : -1;
        arm.xRot = Mth.lerp(weight, arm.xRot, -1.10f);
        arm.yRot = Mth.lerp(weight, arm.yRot, -side * .32f);
        if (player.getOffhandItem().isEmpty()) {
            support.xRot = Mth.lerp(weight, support.xRot, -.98f);
            support.yRot = Mth.lerp(weight, support.yRot, side * .71f);
        }
        model.head.xRot = Mth.lerp(weight * .7f, model.head.xRot, .42f);
        model.hat.copyFrom(model.head);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
    }
}
