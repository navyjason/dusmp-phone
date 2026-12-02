package net.dusmp.phone;

import com.mojang.math.Axis;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.neoforge.client.event.RenderHandEvent;

/** Both meshes share a palm anchor near the bottom outside corner of the glass. */
final class PhoneGrip {
    static void draw(RenderHandEvent e,LocalPlayer player){
        var pose=e.getPoseStack();
        boolean right=player.getMainArm()==HumanoidArm.RIGHT;
        int side=right?1:-1;
        pose.pushPose();
        pose.translate(side*.32,-.27,-.72);
        pose.mulPose(Axis.YP.rotationDegrees(-side*13));
        pose.mulPose(Axis.XP.rotationDegrees(-10));
        pose.mulPose(Axis.ZP.rotationDegrees(side*3));
        if(!player.isInvisible()){
            pose.pushPose();
            pose.translate(side*.093,-.035,-.103);
            pose.mulPose(Axis.ZP.rotationDegrees(side*18));
            pose.mulPose(Axis.XP.rotationDegrees(-53));
            // Vanilla arm geometry is pivoted at the shoulder and extends ten model pixels below it.
            pose.translate(side*6/16.0,-10.25/16.0,0);
            PlayerRenderer renderer=(PlayerRenderer)Handset.mc.getEntityRenderDispatcher().getRenderer(player);
            if(right)renderer.renderRightHand(pose,e.getMultiBufferSource(),e.getPackedLight(),player);
            else renderer.renderLeftHand(pose,e.getMultiBufferSource(),e.getPackedLight(),player);
            pose.popPose();
        }
        pose.translate(-side*.045,.115,-.012);
        var display=right?ItemDisplayContext.FIRST_PERSON_RIGHT_HAND:ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        Handset.mc.getItemRenderer().renderStatic(player,Handset.stack(),display,!right,pose,
                e.getMultiBufferSource(),player.level(),e.getPackedLight(),OverlayTexture.NO_OVERLAY,player.getId());
        pose.popPose();
    }
}
