package me.guivnf.mods.hats.common.hat;

import java.util.List;
import java.util.UUID;
import me.guivnf.mods.hats.common.world.PlayerHatData;
import me.guivnf.mods.hats.common.trade.TradeExchange;
import me.guivnf.mods.hats.common.trade.TradeErrorType;

/** Verifies survival/creative selections and unchanged player profile serialization. */
public final class HatAppearanceCheck {
    private static void require(boolean value) {
        if (!value) throw new AssertionError("Unexpected hat appearance or saved data");
    }

    public static void main(String[] args) throws Exception {
        var hat = new HatDefinition("Hat", null, null, new HatMeta(), HatPack.BUILTIN);
        var meta = new HatMeta();
        meta.accessoryFor = hat.name;
        var accessory = new HatDefinition("Feather", null, null, meta, HatPack.BUILTIN);
        hat.addAccessory(accessory);
        HatRegistry.register(hat);
        HatRegistry.register(accessory);

        var profile = new PlayerHatData(UUID.fromString("797b37c4-f2a8-4595-88a2-d3236cb15a48"));
        profile.tokens = 731;
        var owned = hat.asHatPart(3);
        owned.accessories.getFirst().registryKey = null; // Legacy inventory entries can omit the accessory registry key.
        profile.inventory.add(owned);
        var saved = profile.save();
        var restored = PlayerHatData.load(saved);
        require(saved.equals(restored.save()));

        var choice = savedChoice(owned);
        var appearance = HatAppearance.equip(choice, restored.inventory, false);
        require(appearance != null && appearance.count == 1 && appearance.isShowing);
        require(appearance.accessories.getFirst().getRegistryKey().equals("Hat:Feather"));
        require(appearance.accessories.getFirst().isShowing && appearance.hsb[0] == -0.5f);
        require(saved.equals(restored.save()));
        require(HatAppearance.equip(choice, List.of(), false) == null);
        require(HatAppearance.equip(choice, List.of(), true) != null);
        restored.inventory.getFirst().accessories.clear();
        require(HatAppearance.equip(choice, restored.inventory, false) == null);
        choice.accessories.clear();
        require(HatAppearance.equip(choice, restored.inventory, false) != null);
        choice.registryKey = "Other";
        require(HatAppearance.equip(choice, restored.inventory, true) == null);
        choice.registryKey = hat.getFullName();
        choice.colour[0] = Float.NaN;
        require(HatAppearance.equip(choice, restored.inventory, true) == null);
        var buyer = new PlayerHatData(UUID.fromString("c23a2dee-1385-440c-9685-df71d9883702"));
        var payment = new HatPart("Cap");
        buyer.inventory.add(payment);
        var chosen = savedChoice(owned);
        var quoted = TradeExchange.prepare(profile, List.of(chosen, chosen), buyer, List.of(payment));
        require(quoted.offered().size() == 2 && quoted.offered().getFirst().count == 1);
        require(quoted.offered().getFirst().accessories.getFirst().count == 1);
        profile.inventory.getFirst().count = 1;
        var before = profile.save();
        var buyerBefore = buyer.save();
        try {
            TradeExchange.prepare(profile, quoted.offered(), buyer, quoted.requested()).settle();
            throw new AssertionError("Partially available offer was accepted");
        } catch (TradeExchange.Unavailable failure) {
            require(failure.type == TradeErrorType.SENDER_MISSING_HAT);
        }
        require(before.equals(profile.save()) && buyerBefore.equals(buyer.save()));
        profile.inventory.getFirst().count = 2;
        buyer.inventory.getFirst().isFavourite = true;
        try {
            TradeExchange.prepare(profile, quoted.offered(), buyer, quoted.requested()).settle();
            throw new AssertionError("Unavailable payment was accepted");
        } catch (TradeExchange.Unavailable failure) {
            require(failure.type == TradeErrorType.RECEIVER_MISSING_HAT);
        }
        buyer.inventory.getFirst().isFavourite = false;
        TradeExchange.prepare(profile, quoted.offered(), buyer, quoted.requested()).settle();
        require(profile.inventory.size() == 1 && profile.hasHat("Cap") && profile.inventory.getFirst().count == 1);
        require(buyer.inventory.size() == 1 && buyer.hasHat("Hat") && buyer.inventory.getFirst().count == 2);
        System.out.println("Hats appearance, ownership, creative mode profile round-trip and atomic counted trades passed.");
    }

    private static HatPart savedChoice(HatPart owned) {
        var choice = owned.copy();
        choice.count = 500;
        choice.hsb[0] = -0.5f;
        choice.accessories.getFirst().isShowing = true;
        return choice;
    }
}
