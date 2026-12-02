package net.dusmp.phone.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.dusmp.phone.Handset;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemInHandLayer.class)
abstract class HeldItemLayerMixin {
    @WrapOperation(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"),require=2)
    private ItemStack dusmp$showPhone(LivingEntity entity,Operation<ItemStack> vanilla){
        return Handset.showing(entity)?Handset.stack():vanilla.call(entity);
    }
}
