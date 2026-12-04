package net.dusmp.phone;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.ClientHooks;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/** A nearest-filtered inventory portrait. Only its current angle occupies GPU memory. */
final class HomePlayerSprite implements AutoCloseable {
    private static final int HEIGHT=48;
    private static final EquipmentSlot[] SLOTS=EquipmentSlot.values();
    private static final PlayerModelPart[] SKIN_PARTS=PlayerModelPart.values();
    private TextureTarget target;
    private PlayerPose pose;
    private Appearance appearance;
    private long nextSample, nextTurn;
    private int angle;
    private final int[] viewport=new int[4],scissor=new int[4];

    private record Appearance(ResourceLocation skin,ResourceLocation wardrobe,long wardrobeRevision,
                              Object hat,int equipment,int layers,boolean holdingPhone) {
        static Appearance read(LocalPlayer p) {
            int equipment=1,layers=0;
            for(var slot:SLOTS)equipment=31*equipment+ItemStack.hashItemAndComponents(p.getItemBySlot(slot));
            for(var part:SKIN_PARTS)if(p.isModelPartShown(part))layers|=part.getMask();
            return new Appearance(p.getSkin().texture(),PhoneHeads.selectedSkin(p.getUUID()),
                    RetainedHeads.entry(p.getUUID()).revision,HatsCollection.equipped(),equipment,layers,Handset.showing(p));
        }
    }

    void draw(GuiGraphics graphics,PlayerPreview widget,LocalPlayer player,float yaw) {
        long now=System.nanoTime();
        boolean changed=false;
        if(target==null || now>=nextSample) {
            var current=Appearance.read(player);
            changed=!current.equals(appearance);
            appearance=current;
            nextSample=now+500_000_000L;
        }
        int direction=Math.floorMod(Math.round(yaw/15f),24);
        if(target==null || changed || pose!=PlayerPose.selected() || (angle!=direction && now>=nextTurn)) {
            capture(graphics,widget,player,direction*15f);
            angle=direction;
            pose=PlayerPose.selected();
            nextTurn=now+80_000_000L;
        }
        graphics.flush();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0,target.getColorTextureId());
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        var matrix=graphics.pose().last().pose();
        var quad=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX);
        int x=widget.getX(), y=widget.getY(), right=widget.getRight(), bottom=widget.getBottom();
        quad.addVertex(matrix,x,y,0).setUv(0,1);
        quad.addVertex(matrix,x,bottom,0).setUv(0,0);
        quad.addVertex(matrix,right,bottom,0).setUv(1,0);
        quad.addVertex(matrix,right,y,0).setUv(1,1);
        BufferUploader.drawWithShader(quad.buildOrThrow());
        RenderSystem.disableBlend();
    }

    private void capture(GuiGraphics graphics,PlayerPreview widget,LocalPlayer player,float yaw) {
        graphics.flush();
        int draw=GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int read=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT,viewport);
        boolean clipped=GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        if(clipped)GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX,scissor);
        var projection=RenderSystem.getProjectionMatrix();
        var sorting=RenderSystem.getVertexSorting();
        try {
            if(clipped)RenderSystem.disableScissor();
            if(target==null) {
                int width=Mth.clamp(Math.round(HEIGHT*widget.getWidth()/(float)widget.getHeight()),8,96);
                target=new TextureTarget(width,HEIGHT,true,Minecraft.ON_OSX);
                target.setClearColor(0,0,0,0);
                target.setFilterMode(GL11.GL_NEAREST);
            }
            target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0,target.width,HEIGHT,0,1000,ClientHooks.getGuiFarPlane()),VertexSorting.ORTHOGRAPHIC_Z);
            var mc=Minecraft.getInstance();
            var isolated=new GuiGraphics(mc,mc.renderBuffers().bufferSource());
            widget.drawModel(isolated,player,0,0,target.width,HEIGHT,yaw);
        } finally {
            RenderSystem.setProjectionMatrix(projection,sorting);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,draw);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);
            RenderSystem.viewport(viewport[0],viewport[1],viewport[2],viewport[3]);
            if(clipped)RenderSystem.enableScissor(scissor[0],scissor[1],scissor[2],scissor[3]);
        }
    }

    @Override public void close() {
        if(target!=null){target.destroyBuffers();target=null;}
    }
}
