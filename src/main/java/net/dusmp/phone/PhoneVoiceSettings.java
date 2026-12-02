package net.dusmp.phone;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import su.plo.lib.mod.client.gui.components.Button;
import su.plo.lib.mod.client.gui.screen.ScreenWrapper;
import su.plo.slib.api.chat.component.McTextComponent;
import su.plo.voice.client.ModVoiceClient;
import su.plo.voice.client.gui.settings.VoiceNotAvailableScreen;
import su.plo.voice.client.gui.settings.VoiceScreens;
import su.plo.voice.client.gui.settings.VoiceSettingsScreen;

/** Plasmo owns the full window, native scissor coordinates, widget focus and mouse capture. */
@EventBusSubscriber(modid="dusmp_phone",value=Dist.CLIENT)
final class PhoneVoiceSettings {
    private static PhoneScreen returnTo;
    private static ScreenWrapper active;
    private static Button back;

    static void open(PhoneScreen phone){
        returnTo=phone;
        VoiceScreens.INSTANCE.openSettings(ModVoiceClient.INSTANCE);
    }

    static boolean isOpen(net.minecraft.client.gui.screens.Screen screen){return active!=null && active==screen;}
    private static boolean settings(ScreenWrapper screen){
        return screen.getScreen() instanceof VoiceSettingsScreen || screen.getScreen() instanceof VoiceNotAvailableScreen;
    }

    // Registered by Voice.install, including on the original playtest jar.
    static void opening(ScreenEvent.Opening event){
        if(!Calls.supported()){clear();return;}
        if(event.getNewScreen() instanceof ScreenWrapper next){
            if(returnTo!=null && (event.getCurrentScreen()==returnTo || event.getCurrentScreen()==active)){
                active=next;back=null;
            }else if(settings(next)){
                clear();
                event.setNewScreen(new PhoneScreen("Settings"));
            }
        }else if(active!=null && event.getCurrentScreen()==active){
            clear();
        }
    }

    @SubscribeEvent public static void addBack(ScreenEvent.Render.Pre event){
        if(active==null || event.getScreen()!=active || !settings(active))return;
        var nativeGui=active.getScreen();
        // Native navigation can rebuild its widget list on a tab or resolution change.
        if(back!=null && nativeGui.widgets().contains(back) && back.getX()==active.width-76)return;
        if(back!=null)nativeGui.removeWidget(back);
        back=new Button(active.width-76,8,20,20,McTextComponent.literal("‹"),b->returnToPhone(),new Button.OnTooltip(){
            @Override public void onTooltip(Button button,int x,int y){}
            @Override public void narrateTooltip(java.util.function.Consumer<McTextComponent> reader){
                reader.accept(McTextComponent.literal("Back to phone"));
            }
        });
        nativeGui.addRenderWidget(back);
    }

    static int headerLeft(){
        return active!=null && active.getScreen() instanceof VoiceSettingsScreen settings?18+settings.getTitleWidth():8;
    }
    static int headerWidth(){return back==null?0:back.getX()-headerLeft()-4;}
    @SubscribeEvent public static void nativeHeader(ScreenEvent.Render.Post event){
        if(active==null || event.getScreen()!=active || !settings(active) || back==null)return;
        var gui=event.getGuiGraphics();
        // Plasmo sizes the translated, clickable version title at runtime. Use its free header span.
        int left=headerLeft(),available=headerWidth();
        if(available>=80 && !Calls.active()){
            int width=100;
            float scale=Math.min(1f,(float)available/width);
            gui.pose().pushPose();
            gui.pose().translate(left+(available-width*scale)/2,11,0);
            gui.pose().scale(scale,scale,1);
            DuOsTheme.statusBar(gui,0,0,width);
            gui.pose().popPose();
        }
        int mx=event.getMouseX(),my=event.getMouseY();
        if(mx>=back.getX() && mx<back.getX()+20 && my>=8 && my<28)
            gui.renderTooltip(Minecraft.getInstance().font,net.minecraft.network.chat.Component.literal("Back to phone"),mx,my);
    }

    private static void returnToPhone(){
        PhoneScreen phone=returnTo;
        clear();
        if(phone!=null && Calls.supported())Minecraft.getInstance().setScreen(phone);
    }

    @SubscribeEvent public static void afterNativeClose(ClientTickEvent.Post event){
        if(active==null)return;
        var mc=Minecraft.getInstance();
        // NeoForge emits Opening only for a non-null destination. Esc can close Plasmo directly to the world.
        if(mc.screen==null && mc.player!=null && !mc.player.isDeadOrDying())returnToPhone();
        else if(mc.screen!=active)clear();
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){clear();}

    private static void clear(){returnTo=null;active=null;back=null;}
}
