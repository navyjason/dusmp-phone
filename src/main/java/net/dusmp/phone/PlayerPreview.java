package net.dusmp.phone;

import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/** Portrait of the connected player, through the same dispatcher and layers as the inventory. */
public final class PlayerPreview extends AbstractWidget {
    private static final WeakHashMap<ClientPacketListener, Float> rotations = new WeakHashMap<>();
    private static PlayerPreview rendering;
    private static final float INITIAL_YAW = -13f;
    private HomePlayerSprite sprite;
    private LivingEntity subject;
    private final Quaternionf portrait = new Quaternionf();
    private final Quaternionf camera = new Quaternionf();
    private final Vector3f center = new Vector3f();
    private final float[] saved = new float[8 * 4];
    private PlayerModel<?> model;
    private ModelPart[] limbs;
    private boolean posed;

    public PlayerPreview(int x, int y, int width, int height) {
        super(x, y, width, height, Component.literal("Player model"));
    }

    static PlayerPreview forHome(int x,int y,int width,int height) {
        var preview=new PlayerPreview(x,y,width,height);
        preview.sprite=new HomePlayerSprite();
        return preview;
    }

    void releaseSprite() {
        if(sprite!=null)sprite.close();
    }

    private float rotation() {
        return rotations.getOrDefault(Minecraft.getInstance().getConnection(), INITIAL_YAW);
    }

    private void rotate(float degrees) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) rotations.put(connection, Mth.wrapDegrees(rotation() + degrees));
    }

    @Override protected void onDrag(double mouseX, double mouseY, double dx, double dy) {
        rotate((float) dx * 180f / Math.max(24, getWidth()));
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (isFocused() && (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT)) {
            rotate(key == GLFW.GLFW_KEY_LEFT ? -15f : 15f);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, Component.literal("Player model, " + PlayerPose.selected().label));
        out.add(NarratedElementType.USAGE, Component.literal("Drag or use the left and right arrow keys to rotate."));
    }

    // Called after vanilla has posed the model, before it draws clothing, equipment and modded layers.
    public static boolean poseForInventory(PlayerModel<?> model, LivingEntity entity) {
        if (rendering == null || rendering.subject != entity) return false;
        var pose = PlayerPose.selected();
        if (pose != PlayerPose.STAND) {
            rendering.capture(model);
            var arm = entity.getMainArm();
            if (pose == PlayerPose.WAVE && Handset.showing(entity) && entity.getOffhandItem().isEmpty())
                arm = arm.getOpposite();
            pose.apply(model, arm);
        }
        return true;
    }

    private void capture(PlayerModel<?> next) {
        if (model != next) {
            restore();
            model = next;
            limbs = new ModelPart[] {model.rightArm, model.leftArm, model.rightLeg, model.leftLeg,
                    model.rightSleeve, model.leftSleeve, model.rightPants, model.leftPants};
        }
        if (posed) return;
        for (int i = 0; i < limbs.length; i++) {
            var part = limbs[i];
            saved[4*i] = part.x;
            saved[4*i+1] = part.xRot;
            saved[4*i+2] = part.yRot;
            saved[4*i+3] = part.zRot;
        }
        posed = true;
    }

    private void restore() {
        if (!posed) return;
        for (int i = 0; i < limbs.length; i++) {
            var part = limbs[i];
            part.x = saved[4*i];
            part.xRot = saved[4*i+1];
            part.yRot = saved[4*i+2];
            part.zRot = saved[4*i+3];
        }
        posed = false;
    }

    @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
        var player = Minecraft.getInstance().player;
        if (player == null || getWidth() < 5 || getHeight() < 5) return;
        if (isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard())
            g.renderOutline(getX(), getY(), getWidth(), getHeight(), DuOsTheme.MINT);
        if (sprite != null) {
            sprite.draw(g,this,player,rotation());
            return;
        }
        g.enableScissor(getX(),getY(),getRight(),getBottom());
        try {
            drawModel(g,player,getX(),getY(),getWidth(),getHeight(),rotation());
        } finally {
            g.disableScissor();
        }
    }

    void drawModel(GuiGraphics g, LivingEntity player, int x, int y, int width, int height, float yaw) {
        float scale = Math.min((height - 3) / 2.26f, (width - 3) / PlayerPose.selected().widthInBlocks()) / player.getScale();
        float body = player.yBodyRot, head = player.yHeadRot, oldHead = player.yHeadRotO;
        float direction = player.getYRot(), pitch = player.getXRot();
        var previous = rendering;
        try {
            subject = player;
            rendering = this;
            // Inventory renders a single interpolation endpoint. Keep head and body aligned for a full turn.
            player.yBodyRot = player.yHeadRot = player.yHeadRotO = 180f + yaw;
            player.setYRot(180f + yaw);
            player.setXRot(0f);
            camera.rotationX(.035f);
            portrait.rotationZ((float) Math.PI).mul(camera);
            center.set(0, player.getBbHeight() / 2f + .10f * player.getScale(), 0);
            InventoryScreen.renderEntityInInventory(g, x + width / 2f, y + height / 2f,
                    scale, center, portrait, camera, player);
        } finally {
            rendering = previous;
            subject = null;
            restore();
            player.yBodyRot = body;
            player.yHeadRot = head;
            player.yHeadRotO = oldHead;
            player.setYRot(direction);
            player.setXRot(pitch);
        }
    }
}
