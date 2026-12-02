package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

final class ChatSender {
    private static final int[] NAME_COLORS={0xa2ddaa,0x86dce5,0xf1b18f,0xe6c77e,0xb2b4ed,0xe9a1b5};

    static int teamRgb(JsonObject row){
        String value=PhoneScreen.str(row,"teamColor");
        if(value.length()!=7 || value.charAt(0)!='#')return -1;
        try{return java.util.HexFormat.fromHexDigits(value,1,7);}
        catch(IllegalArgumentException malformed){return -1;}
    }

    static Component heading(JsonObject row){
        String source=PhoneScreen.str(row,"source");
        source=switch(source.toLowerCase(Locale.ROOT)){
            case "islands"->"Islands";case "adventure"->"Adventure";case "discord"->"Discord";
            case "lobby"->"Lobby";case "presmp"->"PreSMP";case "events"->"Events";default->source;
        };
        String team=PhoneScreen.str(row,"senderTeam"),name=PhoneScreen.str(row,"name");
        String display=PhoneScreen.str(row,"displayName");
        if(!display.isBlank())name=display;
        int nameColor=NAME_COLORS[Math.floorMod(name.hashCode(),NAME_COLORS.length)];
        String user=PhoneScreen.str(row,"discordUsername");
        if(source.equals("Discord")){
            if(name.startsWith("@"))name=name.substring(1);
            if(user.startsWith("@"))user=user.substring(1);
            if(!user.isBlank() && !user.equalsIgnoreCase(name))name+=" ("+user+")";
        }
        var result=Component.empty();
        if(!source.isBlank())result.append(Component.literal("["+source+"] ").withStyle(ChatFormatting.GOLD));
        if(!team.isBlank()){
            int rgb=teamRgb(row);
            result.append(Component.literal("["+team+"] ").withColor(rgb<0?ChatHudStyle.MUTED&0xffffff:rgb));
        }
        var nativeName=PassiveChat.sender(row,name);
        return result.append(nativeName==null?Component.literal(name).withColor(nameColor):nativeName);
    }
}
