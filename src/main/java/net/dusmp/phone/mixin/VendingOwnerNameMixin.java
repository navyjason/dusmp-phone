package net.dusmp.phone.mixin;

import java.util.UUID;
import net.dusmp.phone.Handset;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="com.arthou.ducommerce.client.screen.VendingBoxScreen",remap=false)
abstract class VendingOwnerNameMixin {
    @Shadow @Final private BlockPos pos;
    @Shadow private String ownerName;
    @Unique private UUID dusmpPhone$owner;
    @Unique private String dusmpPhone$display;

    @Inject(method={"<init>","applySnapshot"},at=@At("RETURN"),require=0)
    private void dusmpPhone$shopOwner(CallbackInfo ci){
        var client=Minecraft.getInstance();
        if(client.level==null)return;
        var vending=client.level.getBlockEntity(pos);
        if(vending==null)return;
        UUID owner;
        try {
            owner=(UUID)vending.getClass().getMethod("getOwnerId").invoke(vending);
        }catch(ReflectiveOperationException ignored){return;}
        if(owner==null){dusmpPhone$owner=null;dusmpPhone$display=null;return;}
        if(owner.equals(dusmpPhone$owner)){
            if(dusmpPhone$display!=null)ownerName=dusmpPhone$display;
            return;
        }
        dusmpPhone$owner=owner;
        dusmpPhone$display=null;
        Handset.lookupDisplayName(owner,name->{
            if(client.screen==(Object)this && owner.equals(dusmpPhone$owner)){
                dusmpPhone$display=name;
                ownerName=name;
            }
        });
    }
}
