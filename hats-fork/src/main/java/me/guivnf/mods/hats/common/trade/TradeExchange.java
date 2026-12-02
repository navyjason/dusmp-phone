package me.guivnf.mods.hats.common.trade;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import me.guivnf.mods.hats.common.hat.HatPart;
import me.guivnf.mods.hats.common.world.PlayerHatData;

/** All planning and settlement take place within one authoritative server-thread callback. */
public final class TradeExchange {
    public static final class Unavailable extends Exception {
        public final TradeErrorType type;
        public final String hat;
        private Unavailable(TradeErrorType type, String hat) { this.type = type; this.hat = hat; }
    }

    private record Side(PlayerHatData owner, Map<HatPart, Integer> reserved, List<HatPart> units) {
        void debit() {
            reserved.forEach((stock, quantity) -> stock.count -= quantity);
            owner.inventory.removeIf(stock -> reserved.containsKey(stock) && stock.count == 0);
        }
    }

    private final Side sender;
    private final Side receiver;

    private TradeExchange(Side sender, Side receiver) {
        this.sender = sender;
        this.receiver = receiver;
    }

    public static TradeExchange prepare(PlayerHatData sender, List<HatPart> give, PlayerHatData receiver,
                                       List<HatPart> receive) throws Unavailable {
        if (sender.owner.equals(receiver.owner)) throw new Unavailable(TradeErrorType.OUT_OF_RANGE, "");
        return new TradeExchange(plan(sender, give, true), plan(receiver, receive, false));
    }

    public List<HatPart> offered() { return sender.units; }
    public List<HatPart> requested() { return receiver.units; }

    public void settle() {
        sender.debit();
        receiver.debit();
        sender.units.forEach(receiver.owner::addHat);
        receiver.units.forEach(sender.owner::addHat);
    }

    private static Side plan(PlayerHatData owner, List<HatPart> choices, boolean sender) throws Unavailable {
        Map<HatPart, Integer> reserved = new HashMap<>();
        List<HatPart> units = new ArrayList<>(choices.size());
        for (HatPart choice : choices) {
            if (owner.equippedHat != null && owner.equippedHat.name.equals(choice.name)) {
                throw new Unavailable(sender ? TradeErrorType.SENDER_HAT_EQUIPPED : TradeErrorType.RECEIVER_HAT_EQUIPPED, choice.name);
            }
            HatPart stock = null;
            for (HatPart item : owner.inventory) {
                if (item.name.equals(choice.name) && !item.isFavourite && item.count > reserved.getOrDefault(item, 0)) {
                    stock = item;
                    break;
                }
            }
            var missing = sender ? TradeErrorType.SENDER_MISSING_HAT : TradeErrorType.RECEIVER_MISSING_HAT;
            if (stock == null) throw new Unavailable(missing, choice.name);
            HatPart unit = ownedUnit(stock, choice, true, missing);
            reserved.merge(stock, 1, Integer::sum);
            units.add(unit);
        }
        return new Side(owner, reserved, units);
    }

    private static HatPart ownedUnit(HatPart stock, HatPart choice, boolean top, TradeErrorType missing) throws Unavailable {
        HatPart unit = stock.copy();
        unit.count = 1;
        unit.accessories.clear();
        var included = new HashSet<String>();
        for (HatPart selected : choice.accessories) {
            if (top && !selected.isShowing) continue;
            HatPart owned = null;
            for (HatPart accessory : stock.accessories) {
                if (accessory.name.equals(selected.name) && accessory.count > 0) { owned = accessory; break; }
            }
            if (owned == null || !included.add(selected.name)) throw new Unavailable(missing, selected.name);
            HatPart accessory = ownedUnit(owned, selected, false, missing);
            accessory.isShowing = selected.isShowing;
            unit.accessories.add(accessory);
        }
        return unit;
    }
}
