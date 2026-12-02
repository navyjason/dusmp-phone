package net.dusmp.phone;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.HumanoidArm;

enum PlayerPose {
    STAND("Stand"), WAVE("Wave"), POINT("Point"), STRIDE("Stride"),
    CHEER("Cheer"), STRETCH("Stretch"), KICK("Kick"), BALANCE("Balance");

    final String label;
    PlayerPose(String label) { this.label = label; }

    static PlayerPose selected() {
        return PhonePreferences.SPEC.isLoaded() ? PhonePreferences.PLAYER_POSE.get() : STAND;
    }

    float widthInBlocks() {
        return switch (this) {
            case WAVE, CHEER, STRETCH, BALANCE -> 2.25f;
            default -> 1.65f;
        };
    }

    void apply(PlayerModel<?> model, HumanoidArm gestureArm) {
        boolean right = gestureArm == HumanoidArm.RIGHT;
        var arm = right ? model.rightArm : model.leftArm;
        var otherArm = right ? model.leftArm : model.rightArm;
        var leg = right ? model.rightLeg : model.leftLeg;
        var otherLeg = right ? model.leftLeg : model.rightLeg;
        float side = right ? 1f : -1f;
        switch (this) {
            case STAND -> { return; }
            case WAVE -> raise(arm, side);
            case POINT -> angles(arm, -1.5f, -.13f * side, .03f * side);
            case STRIDE -> {
                angles(model.rightLeg, -.58f, 0f, 0f);
                angles(model.leftLeg, .58f, 0f, 0f);
                angles(model.rightArm, .50f, 0f, .10f);
                angles(model.leftArm, -.50f, 0f, -.10f);
            }
            case CHEER -> {
                raise(model.rightArm, 1f);
                raise(model.leftArm, -1f);
                angles(model.rightLeg, -.12f, 0f, .12f);
                angles(model.leftLeg, .10f, 0f, -.12f);
            }
            case STRETCH -> {
                angles(model.rightArm, -.06f, 0f, 1.56f);
                angles(model.leftArm, -.06f, 0f, -1.56f);
            }
            case KICK -> {
                angles(leg, -1.30f, .18f * side, .07f * side);
                angles(otherLeg, .12f, 0f, -.08f * side);
                angles(arm, .55f, 0f, .34f * side);
                angles(otherArm, -.75f, 0f, -.27f * side);
            }
            case BALANCE -> {
                angles(leg, 1.03f, 0f, .24f * side);
                angles(otherLeg, -.10f, 0f, -.04f * side);
                angles(arm, -.38f, 0f, 1.22f * side);
                angles(otherArm, -.83f, 0f, -.76f * side);
            }
        }
        align(model.rightSleeve, model.rightArm);
        align(model.leftSleeve, model.leftArm);
        align(model.rightPants, model.rightLeg);
        align(model.leftPants, model.leftLeg);
    }

    private static void raise(ModelPart arm, float side) {
        // Move the rotating square shoulder toward its outside edge so the sleeve clears the head.
        arm.x = arm.getInitialPose().x - 1.1f * side;
        angles(arm, -2.95f, .05f * side, -.68f * side);
    }

    private static void align(ModelPart clothing, ModelPart limb) {
        clothing.x = limb.x;
        angles(clothing, limb.xRot, limb.yRot, limb.zRot);
    }

    private static void angles(ModelPart part, float pitch, float yaw, float roll) {
        part.xRot = pitch;
        part.yRot = yaw;
        part.zRot = roll;
    }
}
