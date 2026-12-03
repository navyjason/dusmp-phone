package net.dusmp.phone;

import java.text.NumberFormat;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

/** Uses the selected game language, including Minecraft's resource-pack overrides and English fallback. */
final class PhoneI18n {
    static String tr(String key,Object...args){return I18n.get(key,args);}
    static Locale locale(){return Locale.forLanguageTag(Minecraft.getInstance().getLanguageManager().getSelected().replace('_','-'));}
    static String money(long cents){var f=NumberFormat.getNumberInstance(locale());f.setMinimumFractionDigits(2);f.setMaximumFractionDigits(2);return "Du$ "+f.format(java.math.BigDecimal.valueOf(cents,2));}
    static String itemName(com.google.gson.JsonObject row){
        if(!row.has("customName") || row.get("customName").getAsBoolean())return PhoneScreen.str(row,"itemName");
        var id=net.minecraft.resources.ResourceLocation.tryParse(PhoneScreen.str(row,"itemId"));
        return id==null?PhoneScreen.str(row,"itemName"):net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id).getDescription().getString();
    }
    static String error(String value){return tr(switch(value){
        case "Phone network unavailable here","Phone network is offline"->"dusmp_phone.error.offline";
        case "Phone request timed out"->"dusmp_phone.error.timeout";
        default->value;
    });}
}
