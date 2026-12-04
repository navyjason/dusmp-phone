package net.dusmp.phone;

import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.HumanoidArm;

/** Pixel loops used by the Home portrait. */
enum PlayerPose {
    STAND("Breathe", 210, 0,0,1,2,2,3,1,0),
    WAVE("Wave", 145, 0,0,1,2,3,2,3,1,0),
    POINT("Sparkle", 155, 0,0,1,2,3,2,1,0),
    STRIDE("Tiptoe", 150, 0,1,2,3),
    CHEER("Hop", 125, 0,0,1,2,3,2,1,0,0),
    STRETCH("Sleepy", 245, 0,1,2,3,3,2,1,0),
    KICK("Kick", 125, 0,0,1,2,2,3,1,0),
    BALANCE("Sway", 180, 0,1,2,3,2,1);

    static final int FRAMES = 4;
    final String label;
    private final long stepNanos;
    private final int[] sequence;

    PlayerPose(String label, int ms, int... sequence) {
        this.label = label;
        this.stepNanos = ms * 1_000_000L;
        this.sequence = sequence;
    }

    private static final PlayerPose[] LOOPS = values();

    static PlayerPose drawAfter(PlayerPose previous) {
        if (previous == null) return LOOPS[ThreadLocalRandom.current().nextInt(LOOPS.length)];
        int choice = ThreadLocalRandom.current().nextInt(LOOPS.length - 1);
        return LOOPS[choice < previous.ordinal() ? choice : choice + 1];
    }

    int frame(long elapsedNanos) {
        return sequence[(int)(elapsedNanos / stepNanos % sequence.length)];
    }

    float widthInBlocks() {
        return switch (this) {
            case WAVE, CHEER, BALANCE -> 2.25f;
            default -> 1.65f;
        };
    }

    int heightOffset(int frame) {
        return switch (this) {
            case CHEER -> switch (frame) { case 1 -> 1; case 2 -> -2; case 3 -> -4; default -> 0; };
            case STAND, STRIDE -> frame == 1 || frame == 3 ? -1 : 0;
            case STRETCH -> frame >= 2 ? 1 : 0;
            default -> 0;
        };
    }

    void apply(PlayerModel<?> model, HumanoidArm gestureArm, int frame) {
        boolean right = gestureArm == HumanoidArm.RIGHT;
        var arm = right ? model.rightArm : model.leftArm;
        var otherArm = right ? model.leftArm : model.rightArm;
        var leg = right ? model.rightLeg : model.leftLeg;
        var otherLeg = right ? model.leftLeg : model.rightLeg;
        float side = right ? 1f : -1f;
        float lift = frame / 3f;
        float swing = switch (frame) { case 0 -> -1f; case 2 -> 1f; default -> 0f; };
        switch (this) {
            case STAND -> {
                model.head.xRot += .10f * lift;
                model.head.zRot = .06f * swing;
                angles(model.rightArm, -.08f * lift, 0, .07f + .12f * lift);
                angles(model.leftArm, -.08f * lift, 0, -.07f - .12f * lift);
            }
            case WAVE -> {
                // Shift the square shoulder outwards before swinging the sleeve past the cheek.
                arm.x = arm.getInitialPose().x - 1.1f * side;
                angles(arm, -2.72f-.20f*lift, .05f*side, -(.48f+.43f*lift)*side);
                model.head.zRot = -.08f * lift * side;
            }
            case POINT -> {
                angles(arm, -.76f-.85f*lift, -.12f*side, .12f*side);
                angles(otherArm, .08f, 0, -.13f*side);
                model.head.yRot += side*.19f*lift;
            }
            case STRIDE -> {
                angles(model.rightLeg, -.58f*swing, 0, 0);
                angles(model.leftLeg, .58f*swing, 0, 0);
                angles(model.rightArm, .50f*swing, 0, .12f);
                angles(model.leftArm, -.50f*swing, 0, -.12f);
            }
            case CHEER -> {
                angles(model.rightArm, -.35f-2.27f*lift, 0, .27f+.44f*lift);
                angles(model.leftArm, -.35f-2.27f*lift, 0, -.27f-.44f*lift);
                angles(model.rightLeg, -.39f*lift, 0, .13f*lift);
                angles(model.leftLeg, .30f*lift, 0, -.13f*lift);
            }
            case STRETCH -> {
                model.head.xRot += .11f+.28f*lift;
                model.head.zRot = side*(.10f+.13f*lift);
                angles(arm, -.55f-.56f*lift, -.2f*side, -.10f*side);
                angles(otherArm, -.18f, 0, -.12f*side);
            }
            case KICK -> {
                angles(leg, -1.45f*lift, .18f*side, .07f*side);
                angles(otherLeg, .12f*lift, 0, -.08f*side);
                angles(arm, .55f*lift, 0, .34f*side);
                angles(otherArm, -.75f*lift, 0, -.27f*side);
            }
            case BALANCE -> {
                model.head.zRot = -.18f*swing;
                angles(model.rightLeg, -.3f*swing, 0, .09f);
                angles(model.leftLeg, .3f*swing, 0, -.09f);
                angles(model.rightArm, -.24f, 0, 1.02f+.40f*swing);
                angles(model.leftArm, -.24f, 0, -1.02f+.40f*swing);
            }
        }
        align(model.hat, model.head);
        align(model.rightSleeve, model.rightArm);
        align(model.leftSleeve, model.leftArm);
        align(model.rightPants, model.rightLeg);
        align(model.leftPants, model.leftLeg);
    }

    /** Tiny pixel accents are baked with the selected animation, in the margin beside the head. */
    void drawAccent(GuiGraphics g, int width, int frame) {
        if (frame == 0) return;
        int x = Math.min(width-5, width/2+6+frame), y = 12-frame;
        if (this == POINT) {
            int radius = frame == 2 ? 2 : 1;
            g.fill(x-radius,y,x+radius+1,y+1,0xffffbf48);
            g.fill(x,y-radius,x+1,y+radius+1,0xffffdf69);
            g.fill(x,y,x+1,y+1,0xfffff8dd);
        } else if (this == STRETCH) {
            g.fill(x,y,x+3,y+1,0xffa6cde7);
            g.fill(x+1,y+1,x+2,y+2,0xffa6cde7);
            g.fill(x,y+2,x+3,y+3,0xffa6cde7);
        }
    }

    private static void align(ModelPart outer, ModelPart base) {
        outer.x = base.x;
        angles(outer, base.xRot, base.yRot, base.zRot);
    }

    private static void angles(ModelPart part, float pitch, float yaw, float roll) {
        part.xRot = pitch;
        part.yRot = yaw;
        part.zRot = roll;
    }
}
