// Hats Renewed, modified for DuSMP on 2 December 2026. See NOTICE and COPYING.LESSER.
package me.guivnf.mods.hats.client.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Function;

public abstract class HatRenderTypes extends RenderType
{
    protected HatRenderTypes(String pName, VertexFormat pFormat, VertexFormat.Mode pMode,
            int pBufferSize, boolean pAffectsCrumbling, boolean pSortOnUpload,
            Runnable pSetupState, Runnable pClearState)
    {
        super(pName, pFormat, pMode, pBufferSize, pAffectsCrumbling, pSortOnUpload, pSetupState, pClearState);
    }

    private static final Map<ResourceLocation, RenderType> translucent = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> culled = new HashMap<>();

    private static final Function<ResourceLocation, RenderType> HAT_TRANSLUCENT =
            texture ->
            {
                CompositeState state = CompositeState.builder()
                        .setShaderState(new ShaderStateShard(GameRenderer::getRendertypeEntityTranslucentShader))
                        .setTextureState(new TextureStateShard(texture, false, false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .setWriteMaskState(COLOR_DEPTH_WRITE)
                        .createCompositeState(false);
                return create("hat_entity_translucent_no_cull",
                        DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                        1536, true, true, state);
            };

    private static final Function<ResourceLocation, RenderType> HAT_TRANSLUCENT_CULL =
            texture ->
            {
                CompositeState state = CompositeState.builder()
                        .setShaderState(new ShaderStateShard(GameRenderer::getRendertypeEntityTranslucentCullShader))
                        .setTextureState(new TextureStateShard(texture, false, false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .setWriteMaskState(COLOR_DEPTH_WRITE)
                        .createCompositeState(false);
                return create("hat_entity_translucent",
                        DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                        1536, true, true, state);
            };

    public static RenderType hatTranslucent(ResourceLocation texture)
    {
        return translucent.computeIfAbsent(texture, HAT_TRANSLUCENT);
    }

    public static RenderType hatTranslucentCull(ResourceLocation texture)
    {
        return culled.computeIfAbsent(texture, HAT_TRANSLUCENT_CULL);
    }

    static void release(ResourceLocation texture) {
        translucent.remove(texture);
        culled.remove(texture);
    }
}
