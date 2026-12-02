package net.dusmp.phone;

import java.util.List;
import java.util.UUID;
import com.mojang.authlib.GameProfile;
import me.chrr.camerapture.Camerapture;
import me.chrr.camerapture.entity.PictureFrameEntity;
import me.chrr.camerapture.item.AlbumItem;
import me.chrr.camerapture.item.PictureItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(PhoneMod.ID)
@PrefixGameTestTemplate(false)
public final class PhysicalCameraGameTests {
    @GameTest(template = "empty")
    public static void printFrameAndAlbum(GameTestHelper test) {
        var level = test.getLevel();
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "GalleryRecipient"));
        var inventory = player.getInventory();
        inventory.setItem(1, new ItemStack(Items.PAPER, 2));
        player.setItemInHand(InteractionHand.MAIN_HAND, PhoneMod.PHONE.toStack());
        UUID picture = UUID.randomUUID();
        try {
            Backend.givePrint(player, picture, "Photographer");
            test.fail("Handset produced a physical print");
        } catch (IllegalStateException expected) {
            test.assertTrue(inventory.countItem(Items.PAPER) == 2, "Denied print consumed paper");
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Camerapture.CAMERA));
        Backend.givePrint(player, picture, "Photographer");
        test.assertTrue(inventory.countItem(Items.PAPER) == 1, "Camera must charge exactly one paper");
        var stack = inventory.items.stream().filter(s -> s.is(Camerapture.PICTURE)).findFirst().orElseThrow();
        var data = PictureItem.getPictureData(stack);
        test.assertTrue(data.id().equals(picture) && data.creator().equals("Photographer"), "Physical photo lost identity");
        var album = new ItemStack(Camerapture.ALBUM);
        album.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(stack)));
        var restored = ItemStack.parseOptional(level.registryAccess(), (CompoundTag)album.save(level.registryAccess()));
        test.assertTrue(PictureItem.getPictureData(AlbumItem.getPictures(restored).getFirst()).equals(data), "Album lost photo");
        var frame = new PictureFrameEntity(level, test.absolutePos(BlockPos.ZERO), Direction.NORTH);
        frame.setItemStack(stack);
        var saved = new CompoundTag();
        frame.addAdditionalSaveData(saved);
        var restoredFrame = new PictureFrameEntity(level,test.absolutePos(BlockPos.ZERO),Direction.NORTH);
        restoredFrame.readAdditionalSaveData(saved);
        test.assertTrue(PictureItem.getPictureData(restoredFrame.getItemStack()).equals(data), "Frame lost photo");
        for (String id : List.of("picture_cloning", "album_cloning")) {
            test.assertTrue(level.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath("camerapture", id)).isEmpty(),
                    "Crafting table still duplicates physical photographs via " + id);
        }
        test.succeed();
    }
}
