package net.dusmp.phone;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.StringUtil;
import org.apache.commons.lang3.StringUtils;
import org.lwjgl.glfw.GLFW;

/** Brigadier's real server command tree, client command dispatcher and Minecraft chat history. */
final class SlateCommandBar {
    final CommandSuggestions suggestions;
    private final Minecraft mc=Minecraft.getInstance();
    private final EditBox input;
    private int history;
    private String pending="";

    SlateCommandBar(Screen screen,EditBox input){
        this.input=input;
        history=mc.gui.getChat().getRecentChat().size();
        suggestions=new CommandSuggestions(mc,screen,input,mc.font,false,false,1,10,true,0xee25272e);
        suggestions.setAllowHiding(false);
    }
    void changed(){
        suggestions.setAllowSuggestions(input.getValue().length()>1);
        suggestions.updateCommandInfo();
    }
    boolean key(int key,int scan,int mods){
        if(suggestions.keyPressed(key,scan,mods))return true;
        if(key!=GLFW.GLFW_KEY_UP && key!=GLFW.GLFW_KEY_DOWN)return false;
        var recent=mc.gui.getChat().getRecentChat();
        int next=Math.clamp(history+(key==GLFW.GLFW_KEY_UP?-1:1),0,recent.size());
        if(next!=history){
            if(history==recent.size())pending=input.getValue();
            input.setValue(next==recent.size()?pending:recent.get(next));
            history=next;suggestions.setAllowSuggestions(false);
        }
        return true;
    }
    void execute(){
        String text=StringUtil.trimChatMessage(StringUtils.normalizeSpace(input.getValue().trim()));
        if(text.length()<2 || !text.startsWith("/") || mc.player==null)return;
        mc.gui.getChat().addRecentChat(text);
        history=mc.gui.getChat().getRecentChat().size();pending="";
        mc.player.connection.sendCommand(text.substring(1));
    }
}
