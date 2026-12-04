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

/** Four inventory frames share a tiny pixel atlas. A warmed loop only changes texture coordinates. */
final class HomePlayerSprite implements AutoCloseable {
    private static final int HEIGHT=48;
    private static final EquipmentSlot[] SLOTS=EquipmentSlot.values();
    private static final PlayerModelPart[] SKIN_PARTS=PlayerModelPart.values();
    private TextureTarget target;
    private PlayerPose pose;
    private Appearance appearance;
    private long nextSample, nextTurn;
    private int angle, validFrames, cellWidth;
    private long started;
    private int currentFrame;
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
        PlayerPose selected=PlayerPose.selected();
        if(target==null || selected!=pose)started=now;
        if(target==null || changed || selected!=pose || (angle!=direction && now>=nextTurn)) {
            angle=direction;
            pose=selected;
            validFrames=0;
            nextTurn=now+80_000_000L;
        }
        currentFrame=selected.frame(now-started);
        if((validFrames & (1<<currentFrame))==0) {
            capture(graphics,widget,player,angle*15f,currentFrame);
            validFrames|=1<<currentFrame;
        }
        graphics.flush();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0,target.getColorTextureId());
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        var matrix=graphics.pose().last().pose();
        var quad=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX);
        int x=widget.getX(), y=widget.getY(), right=widget.getRight(), bottom=widget.getBottom();
        float u0=currentFrame/(float)PlayerPose.FRAMES, u1=(currentFrame+1)/(float)PlayerPose.FRAMES;
        quad.addVertex(matrix,x,y,0).setUv(u0,1);
        quad.addVertex(matrix,x,bottom,0).setUv(u0,0);
        quad.addVertex(matrix,right,bottom,0).setUv(u1,0);
        quad.addVertex(matrix,right,y,0).setUv(u1,1);
        BufferUploader.drawWithShader(quad.buildOrThrow());
        RenderSystem.disableBlend();
    }

    private void capture(GuiGraphics graphics,PlayerPreview widget,LocalPlayer player,float yaw,int frame) {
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
                cellWidth=Mth.clamp(Math.round(HEIGHT*widget.getWidth()/(float)widget.getHeight()),8,96);
                target=new TextureTarget(cellWidth*PlayerPose.FRAMES,HEIGHT,true,Minecraft.ON_OSX);
                target.setClearColor(0,0,0,0);
                target.setFilterMode(GL11.GL_NEAREST);
            }
            if(validFrames==0)target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);
            RenderSystem.viewport(frame*cellWidth,0,cellWidth,HEIGHT);
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0,cellWidth,HEIGHT,0,1000,ClientHooks.getGuiFarPlane()),VertexSorting.ORTHOGRAPHIC_Z);
            var mc=Minecraft.getInstance();
            var isolated=new GuiGraphics(mc,mc.renderBuffers().bufferSource());
            widget.drawModel(isolated,player,cellWidth,HEIGHT,yaw,frame);
            pose.drawAccent(isolated,cellWidth,frame);
            isolated.flush();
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
