package net.dusmp.phone.mixin;

import java.io.File;
import net.minecraft.client.renderer.texture.HttpTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(HttpTexture.class)
public interface HeadSkinFile {
    @Accessor("file") File dusmpPhone$skinFile();
}
