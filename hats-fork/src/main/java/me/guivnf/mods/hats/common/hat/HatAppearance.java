package me.guivnf.mods.hats.common.hat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/** Apply visual choices to copies of authoritative items. Never copy client inventory or model IDs into saves. */
public final class HatAppearance {
    private HatAppearance() {}

    @Nullable
    public static HatPart equip(HatPart requested, List<HatPart> owned, boolean creative) {
        HatDefinition definition = HatRegistry.get(requested.name);
        if (definition == null || definition.isAccessory() || !matches(requested, definition)) return null;

        HatPart source = creative ? definition.asHatPart(1) : find(owned, definition);
        if (source == null) return null;
        HatPart result = apply(requested, source, definition);
        if (result != null) result.isShowing = true;
        return result;
    }

    private static boolean matches(HatPart part, HatDefinition definition) {
        return part.name.equals(definition.name)
            && (part.registryKey == null || part.registryKey.equals(definition.getFullName()));
    }

    @Nullable
    private static HatPart find(List<HatPart> parts, HatDefinition definition) {
        for (HatPart part : parts) {
            if (part.count > 0 && matches(part, definition)) return part;
        }
        return null;
    }

    @Nullable
    private static HatPart apply(HatPart choice, HatPart owned, HatDefinition definition) {
        HatPart out = new HatPart(owned.name);
        out.registryKey = definition.getFullName();
        out.isFavourite = owned.isFavourite;
        out.isNew = owned.isNew;
        out.isShowing = choice.isShowing;
        out.enchanted = choice.enchanted;
        if (!copySliders(choice.colour, out.colour, 0) || !copySliders(choice.hsb, out.hsb, -1)) return null;

        Set<String> selected = new HashSet<>();
        for (HatPart child : choice.accessories) {
            HatDefinition model = null;
            for (HatDefinition candidate : definition.getAccessories()) {
                if (matches(child, candidate)) { model = candidate; break; }
            }
            if (model == null || !selected.add(model.getFullName())) return null;
            HatPart inventory = find(owned.accessories, model);
            if (inventory == null) return null;
            HatPart visual = apply(child, inventory, model);
            if (visual == null) return null;
            out.accessories.add(visual);
        }
        return out;
    }

    private static boolean copySliders(float[] values, float[] out, int minimum) {
        for (int i = 0; i < out.length; i++) {
            float value = values[i];
            if (!Float.isFinite(value) || value < minimum || value > 1f) return false;
            out[i] = value;
        }
        return true;
    }
}
