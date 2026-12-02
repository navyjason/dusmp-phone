package net.dusmp.phone;

import java.util.UUID;
import me.guivnf.mods.hats.client.DuOsHats;
import me.guivnf.mods.hats.client.trade.ClientTradeState;
import me.guivnf.mods.hats.common.trade.TradeErrorType;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

final class HatAppBindings implements DuOsHats.Screens {
    static void install(){DuOsHats.install(new HatAppBindings());}
    @Override public void open(){HatsAppScreen.open();}
    @Override public void openLauncher(){HatsAppScreen.openLauncher();}
    @Override public void openPlacement(){HatPlacementEditor.open(Handset.mc.screen);}
    @Override public void tradeChanged(){HatTradeScreens.changed();}
    @Override public void incomingOffer(UUID id){
        var offer=ClientTradeState.getIncomingOffer(id);if(offer==null)return;
        HatTradeScreens.changed();HatTradeScreens.notice("Hat offer from "+offer.senderName+" · Hats → Trade → Offers");
        if(!Handset.silent && Handset.mc.player!=null)Handset.mc.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP,0.3f,1.3f);
    }
    @Override public void tradePartnerLeft(UUID partner){HatTradeScreens.partnerLeft(partner);}
    @Override public void tradeResolved(boolean accepted,String otherName){
        HatTradeScreens.changed();HatTradeScreens.notice("Trade with "+otherName+(accepted?" accepted":" declined"));
    }
    @Override public void tradeError(TradeErrorType type,String details){
        ClientTradeState.consumeError();
        HatTradeScreens.notice(Component.translatable(type.messageKey(),details==null?"":details).getString());
    }
}

