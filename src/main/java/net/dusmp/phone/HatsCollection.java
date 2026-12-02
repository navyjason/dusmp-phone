package net.dusmp.phone;

import dev.architectury.networking.NetworkManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import me.guivnf.mods.hats.client.cache.ClientHatCache;
import me.guivnf.mods.hats.client.gui.ClientFavourites;
import me.guivnf.mods.hats.common.hat.HatDefinition;
import me.guivnf.mods.hats.common.hat.HatPart;
import me.guivnf.mods.hats.common.hat.HatRegistry;
import me.guivnf.mods.hats.common.network.HatsNetwork;
import me.guivnf.mods.hats.common.network.packet.PacketHatCustomisation;
import net.minecraft.client.Minecraft;

/** Presents the current Hats collection. Previews never change the inventory or the worn hat. */
final class HatsCollection {
    enum Sort {
        NAME("Name"), RARITY("Rarity"), COUNT("Copies"), PARTS("Accessories");
        final String label;
        Sort(String label){this.label=label;}
    }

    static HatPart equipped(){
        var player=Minecraft.getInstance().player;
        return player==null?null:ClientHatCache.getEntityHat(player.getUUID());
    }
    static boolean creative(){
        var player=Minecraft.getInstance().player;
        return player!=null && player.getAbilities().instabuild;
    }
    static String name(HatPart part){
        HatDefinition def=HatRegistry.get(part.getRegistryKey());
        return def==null?part.name:def.name;
    }
    private static HatPart part(HatDefinition def){
        HatPart value=new HatPart(def.name);
        value.registryKey=def.getFullName();
        return value;
    }
    static List<HatPart> available(boolean launcher){
        var hats=new ArrayList<HatPart>();
        if(!launcher && creative()){
            for(HatDefinition definition:HatRegistry.getAll()){
                if(!definition.isAccessory())hats.add(part(definition));
            }
        }else{
            for(HatPart owned:ClientHatCache.getLocalInventory()){
                HatDefinition def=HatRegistry.get(owned.getRegistryKey());
                if(owned.count<=0 || def==null || def.isAccessory())continue;
                if(launcher && (owned.isFavourite || ClientFavourites.isFavourite(owned.name)))continue;
                hats.add(owned);
            }
        }
        return hats;
    }
    static List<HatPart> filter(List<HatPart> hats,String query,Sort sort){
        String text=query.trim().toLowerCase(Locale.ROOT);
        Comparator<HatPart> byName=Comparator.comparing(p->{
            String name=name(p);
            int after=name.startsWith("(")?name.indexOf(')')+1:0;
            return after>0 && after<name.length()?name.substring(after).stripLeading():name;
        },String.CASE_INSENSITIVE_ORDER);
        Comparator<HatPart> bySort=switch(sort){
            case NAME -> byName;
            case RARITY -> Comparator.comparing((HatPart p)->HatRegistry.get(p.getRegistryKey()).meta.contributorUuid==null)
                    .thenComparing(Comparator.<HatPart>comparingInt(p->HatRegistry.get(p.getRegistryKey()).getRarity().ordinal()).reversed());
            case COUNT -> Comparator.<HatPart>comparingInt(p->p.count).reversed();
            case PARTS -> Comparator.comparing((HatPart p)->HatRegistry.get(p.getRegistryKey()).getAccessories().isEmpty());
        };
        return hats.stream().filter(p->name(p).toLowerCase(Locale.ROOT).contains(text))
                .sorted(Comparator.comparing((HatPart p)->!ClientFavourites.isFavourite(p.name))
                        .thenComparing(bySort).thenComparing(byName)).toList();
    }
    static HatPart preview(HatPart owned){
        HatPart worn=equipped();
        boolean same=worn!=null && worn.getRegistryKey().equals(owned.getRegistryKey());
        HatPart draft=(same?worn:owned).copy();
        draft.isShowing=true;
        draft.accessories.clear();
        HatDefinition def=HatRegistry.get(owned.getRegistryKey());
        if(def!=null)for(HatDefinition accessory:def.getAccessories()){
            HatPart inventoryPart=owned.accessories.stream().filter(p->p.name.equals(accessory.name) && p.count>0).findFirst().orElse(null);
            if(inventoryPart==null && !creative())continue;
            HatPart value=inventoryPart==null?part(accessory):inventoryPart.copy();
            if(same)value.isShowing=worn.accessories.stream().anyMatch(p->p.name.equals(value.name) && p.isShowing);
            draft.accessories.add(value);
        }
        return draft;
    }
    static boolean matches(HatPart a,HatPart b){
        if(a==null || b==null || !a.getRegistryKey().equals(b.getRegistryKey()) || a.enchanted!=b.enchanted
                || !Arrays.equals(a.colour,b.colour) || !Arrays.equals(a.hsb,b.hsb))return false;
        return visible(a).equals(visible(b));
    }
    private static List<String> visible(HatPart hat){
        return hat.accessories.stream().filter(p->p.isShowing).map(p->p.name).sorted().toList();
    }
    static String conflicting(HatPart candidate, List<HatPart> parts){
        HatDefinition def=HatRegistry.get(candidate.getRegistryKey());
        if(candidate.isShowing || def==null || def.meta.accessoryLayers.isEmpty())return "";
        for(var other:parts){
            var otherDef=HatRegistry.get(other.getRegistryKey());
            if(other!=candidate && other.isShowing && otherDef!=null &&
                    !java.util.Collections.disjoint(def.meta.accessoryLayers,otherDef.meta.accessoryLayers))return name(other);
        }
        return "";
    }
    static void wear(HatPart part){
        NetworkManager.sendToServer(HatsNetwork.HAT_CUSTOMISATION,PacketHatCustomisation.encode(part));
    }
}
