package me.guivnf.mods.hats.client.gui;

import me.guivnf.mods.hats.client.cache.ClientHatCache;
import me.guivnf.mods.hats.client.compat.EpicFightCompat;
import me.guivnf.mods.hats.client.render.LayerHat;
import me.guivnf.mods.hats.common.hat.HatPart;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;

public final class HatPreviewRenderer
{
    private HatPreviewRenderer() {}

    public static void render(GuiGraphics g, Player player, HatPart hat,
                              int centerX, int footY, int scale,
                              int scissorX1, int scissorY1, int scissorX2, int scissorY2)
    {
        render(g,player,hat,centerX,footY,scale,scissorX1,scissorY1,scissorX2,scissorY2,0f,-8f);
    }

    public static void render(GuiGraphics g, Player player, HatPart hat, int centerX, int footY, int scale,
                              int scissorX1, int scissorY1, int scissorX2, int scissorY2,float yaw,float pitch) {
        HatPart prev = ClientHatCache.getEntityHat(player.getUUID());

        HatPart show = hat.copy();
        show.isShowing = true;
        ClientHatCache.setEntityHat(player.getUUID(), show);

        Quaternionf cam = new Quaternionf().rotateZ((float) Math.PI);
        Quaternionf entity = new Quaternionf().rotateY((float) Math.toRadians(-25.0));

        float prevBodyYaw    = player.yBodyRot;
        float prevYRot       = player.getYRot();
        float prevXRot       = player.getXRot();
        float prevYHeadO     = player.yHeadRotO;
        float prevYHead      = player.yHeadRot;
        float prevWalkDist   = player.walkDist;
        float prevWalkDistO  = player.walkDistO;
        boolean prevOnGround = player.onGround();

        float prevBodyO=player.yBodyRotO, prevPitchO=player.xRotO;
        player.yBodyRot = player.yBodyRotO = 180f + yaw;
        player.setYRot(180f+yaw);
        player.setXRot(pitch);player.xRotO=pitch;
        player.yHeadRot = 180f+yaw;
        player.yHeadRotO = 180f+yaw;
        player.walkDist  = 0f;
        player.walkDistO = 0f;
        player.setOnGround(true);

        g.enableScissor(scissorX1, scissorY1, scissorX2, scissorY2);
        LayerHat.RENDERING_HAT_GUI_PREVIEW.set(true);
        EpicFightCompat.GUI_PREVIEW_ACTIVE = true;
        try {
            InventoryScreen.renderEntityInInventory(g, centerX, footY, scale, new org.joml.Vector3f(), cam, entity, player);
        } finally {
            EpicFightCompat.GUI_PREVIEW_ACTIVE = false;
            LayerHat.RENDERING_HAT_GUI_PREVIEW.set(false);
            g.disableScissor();

            player.yBodyRot = prevBodyYaw;player.yBodyRotO=prevBodyO;player.xRotO=prevPitchO;
            player.setYRot(prevYRot);
            player.setXRot(prevXRot);
            player.yHeadRotO = prevYHeadO;
            player.yHeadRot = prevYHead;
            player.walkDist  = prevWalkDist;
            player.walkDistO = prevWalkDistO;
            player.setOnGround(prevOnGround);

            ClientHatCache.setEntityHat(player.getUUID(), prev);
        }
    }
}
