package net.dusmp.phone;

import dev.architectury.networking.NetworkManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import me.guivnf.mods.hats.client.cache.ClientHatCache;
import me.guivnf.mods.hats.client.trade.ClientTradeState;
import me.guivnf.mods.hats.common.hat.HatPart;
import me.guivnf.mods.hats.common.network.HatsNetwork;
import me.guivnf.mods.hats.common.network.packet.PacketCloseTradeBuilder;
import me.guivnf.mods.hats.common.network.packet.PacketRequestNearbyPlayers;
import me.guivnf.mods.hats.common.network.packet.PacketRequestPeerInventory;
import me.guivnf.mods.hats.common.network.packet.PacketRespondTradeOffer;
import me.guivnf.mods.hats.common.network.packet.PacketSendTradeOffer;
import me.guivnf.mods.hats.common.trade.TradeOffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Trades use the Hats server's nearby-player, inventory, offer and confirmation packets. */
final class HatTradeScreens extends HatsToolScreen {
    private enum Page { PEOPLE, INBOX, BUILDER, ITEM, REVIEW, INCOMING, LINE }
    private Page page=Page.PEOPLE;
    private UUID target,offerId;
    private final Map<UUID,String> names=new LinkedHashMap<>();
    private boolean readingNames;
    private long nextNamesRead;

    @Override public void tick(){
        super.tick();
        if(readingNames || System.nanoTime()<nextNamesRead || !Handset.idle())return;
        var ids=new java.util.LinkedHashSet<UUID>();
        ClientTradeState.getNearby().forEach(p->ids.add(p.uuid()));
        ClientTradeState.getIncomingOffers().forEach(o->ids.add(o.senderUuid));
        if(target!=null)ids.add(target);
        var players=new com.google.gson.JsonArray();
        ids.stream().filter(id->!names.containsKey(id)).limit(64).forEach(id->players.add(id.toString()));
        nextNamesRead=System.nanoTime()+2_000_000_000L;
        if(players.isEmpty())return;
        var q=new com.google.gson.JsonObject();q.add("players",players);
        readingNames=true;
        Handset.request("player_names",q,r->{
            readingNames=false;
            if(!r.has("names"))return;
            var found=r.getAsJsonObject("names");
            for(var id:players){
                String key=id.getAsString();
                names.put(UUID.fromString(key),PhoneScreen.str(found,key));
            }
            if(Minecraft.getInstance().screen==this)changed();
        });
    }
    private String playerName(UUID id,String account){
        String name=names.get(id);
        return name==null || name.isEmpty()?account:name;
    }
    private String targetName="",query="",selectedLine="";
    private Page lineParent;
    private EditBox search;
    private boolean giving=true;
    private final Map<String,HatPart> offered=new LinkedHashMap<>(),requested=new LinkedHashMap<>();
    private HatPart item,available;
    private HatTradeScreens(Screen parent){super(parent,"Hat trades");}
    static void open(Screen parent){
        Minecraft.getInstance().setScreen(new HatTradeScreens(parent));requestNearby();
    }
    private static void requestNearby(){
        ClientTradeState.clearNearby();
        NetworkManager.sendToServer(HatsNetwork.REQUEST_NEARBY_PLAYERS,PacketRequestNearbyPlayers.encode());
    }
    static void changed(){
        if(Minecraft.getInstance().screen instanceof HatTradeScreens screen){
            if(screen.search!=null)screen.query=screen.search.getValue();
            if((screen.page==Page.INCOMING || screen.page==Page.LINE && screen.lineParent==Page.INCOMING)
                    && ClientTradeState.getIncomingOffer(screen.offerId)==null){
                screen.page=Page.INBOX;screen.first=0;screen.status="Offer closed";
            }
            screen.rebuildWidgets();
        }
    }
    static void partnerLeft(UUID id){
        if(id.equals(ClientTradeState.getActiveBuilderTarget()))ClientTradeState.setActiveBuilderTarget(null);
        if(Minecraft.getInstance().screen instanceof HatTradeScreens s && id.equals(s.target)){
            s.target=null;s.show(Page.PEOPLE);
            s.status="Trade partner left range";requestNearby();
        }
    }
    static void notice(String message){
        var mc=Minecraft.getInstance();
        if(mc.screen instanceof HatTradeScreens s){s.status=message;}
        else if(mc.player!=null)mc.player.displayClientMessage(Component.literal(message),true);
    }
    private void show(Page next){page=next;search=null;reset();}
    private void side(boolean give){giving=give;query="";show(Page.BUILDER);}
    private Map<String,HatPart> selection(){return giving?offered:requested;}
    private void choosePartner(UUID id,String name){
        offered.clear();requested.clear();target=id;targetName=name;giving=true;query="";
        ClientTradeState.clearPeerInventory(id);ClientTradeState.setActiveBuilderTarget(id);
        NetworkManager.sendToServer(HatsNetwork.REQUEST_PEER_INVENTORY,PacketRequestPeerInventory.encode(id));show(Page.BUILDER);
    }
    private void closeBuilder(){
        if(target==null)return;
        if(target.equals(ClientTradeState.getActiveBuilderTarget())){
            ClientTradeState.setActiveBuilderTarget(null);
            if(minecraft.getConnection()!=null)NetworkManager.sendToServer(HatsNetwork.CLOSE_TRADE_BUILDER,PacketCloseTradeBuilder.encode());
        }
        target=null;
    }
    @Override public void removed(){closeBuilder();}
    @Override void back(){
        switch(page){
            case PEOPLE,INBOX -> super.back();
            case INCOMING -> show(Page.INBOX);
            case LINE -> show(lineParent);
            case ITEM,REVIEW -> show(Page.BUILDER);
            case BUILDER -> {closeBuilder();show(Page.PEOPLE);requestNearby();}
        }
    }
    @Override String heading(){return switch(page){
        case PEOPLE,INBOX->"Hat trades";case BUILDER->playerName(target,targetName);case ITEM->item.name;
        case REVIEW->"Review trade";case INCOMING->"Trade offer";case LINE->"Trade detail";
    };}
    @Override void controls(){
        navigation();search=null;
        if(page==Page.PEOPLE || page==Page.INBOX){
            pair(32,"Nearby",()->{show(Page.PEOPLE);requestNearby();},"Offers ("+ClientTradeState.getIncomingOffers().size()+")",()->show(Page.INBOX));
            if(page==Page.PEOPLE){
                list(ClientTradeState.getNearby(),55,h-31,e->playerName(e.uuid(),e.name()),e->choosePartner(e.uuid(),e.name()));
            }else list(List.copyOf(ClientTradeState.getIncomingOffers()),55,h-31,o->playerName(o.senderUuid,o.senderName),o->{offerId=o.offerId;show(Page.INCOMING);});
        }else if(page==Page.BUILDER)builder();
        else if(page==Page.ITEM)itemControls();
        else if(page!=Page.LINE)review();
    }
    private void builder(){
        if(status.equals("Loading inventory") || status.equals("No tradeable hats") || status.equals("No matching hats"))status="";
        pair(32,"You give ("+count(offered)+")",()->side(true),"You get ("+count(requested)+")",()->side(false));
        search=input(10,54,w-66,"Search hats",query);
        action(w-52,54,42,"Find",()->{query=search.getValue();first=0;rebuildWidgets();});
        List<HatPart> stock=giving?ClientHatCache.getLocalInventory():ClientTradeState.getPeerInventory(target);
        HatPart equipped=giving?ClientHatCache.getLocalEquipped():ClientTradeState.getPeerEquipped(target);
        String needle=query.strip().toLowerCase(Locale.ROOT);
        if(stock!=null){
            List<HatPart> choices=stock.stream().filter(h->h.count>0 && !h.isFavourite && (equipped==null || !equipped.name.equals(h.name)))
                    .filter(h->h.name.toLowerCase(Locale.ROOT).contains(needle)).toList();
            list(choices,76,h-53,h->h.name+"  ×"+h.count,h->{
                available=h;var existing=selection().get(h.name);item=(existing==null?h:existing).copy();
                if(existing==null)item.count=0;show(Page.ITEM);
            });
            if(choices.isEmpty())status=needle.isEmpty()?"No tradeable hats":"No matching hats";
        }else status="Loading inventory";
        button(10,h-49,w-20,17,"Review offer",DuOsButton.Style.PRIMARY,()->show(Page.REVIEW)).active=!offered.isEmpty() || !requested.isEmpty();
    }
    private static int count(Map<String,HatPart> parts){return parts.values().stream().mapToInt(p->p.count).sum();}
    private void itemControls(){
        int half=(w-22)/2;
        action(10,49,half,"− One",()->{item.count--;rebuildWidgets();}).active=item.count>0;
        action(12+half,49,w-22-half,"+ One",()->{item.count++;rebuildWidgets();}).active=item.count<available.count;
        list(item.accessories,77,h-53,a->(a.isShowing?"✓ ":"")+a.name,a->{a.isShowing=!a.isShowing;rebuildWidgets();});
        button(10,h-49,w-20,17,"Apply selection",DuOsButton.Style.PRIMARY,()->{
            if(item.count==0)selection().remove(item.name);else selection().put(item.name,item.copy());
            show(Page.BUILDER);
        });
    }
    private static List<HatPart> units(Map<String,HatPart> selected){
        var result=new ArrayList<HatPart>();
        for(var part:selected.values())for(int i=0;i<part.count;i++){var unit=part.copy();unit.count=1;result.add(unit);}
        return result;
    }
    private static List<String> summary(Collection<HatPart> give,Collection<HatPart> get){
        var result=new ArrayList<String>();summarize(result,"Give",give);summarize(result,"Get",get);return result;
    }
    private static void summarize(List<String> rows,String verb,Collection<HatPart> units){
        if(units.isEmpty()){rows.add(verb+"  ·  Nothing");return;}
        var grouped=new LinkedHashMap<String,Integer>();
        for(var p:units){
            var extras=p.accessories.stream().filter(a->a.isShowing).map(a->a.name).toList();
            String label=p.name+(extras.isEmpty()?"":" + "+String.join(", ",extras));grouped.merge(label,p.count,Integer::sum);
        }
        grouped.forEach((name,n)->rows.add(verb+"  ·  "+name+(n>1?" ×"+n:"")));
    }
    private void review(){
        var incoming=page==Page.INCOMING?ClientTradeState.getIncomingOffer(offerId):null;
        if(page==Page.INCOMING && incoming==null){status="Offer closed";return;}
        var rows=incoming==null?summary(offered.values(),requested.values()):summary(incoming.receiverHats,incoming.senderHats);
        int size=Math.max(1,(h-127)/19);first=Math.min(first,Math.max(0,rows.size()-1));
        for(int i=first;i<Math.min(rows.size(),first+size);i++){
            String line=rows.get(i);
            var row=action(10,55+(i-first)*19,w-20,line,()->{selectedLine=line;lineParent=page;show(Page.LINE);});
            row.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(line)));
        }
        if(rows.size()>size || first>0)pair(h-70,"Previous",()->{first=Math.max(0,first-size);rebuildWidgets();},"Next",()->{first=Math.min(Math.max(0,rows.size()-size),first+size);rebuildWidgets();});
        if(incoming!=null)pair(h-46,"Decline",()->respond(false),"Accept trade",()->respond(true));
        else button(10,h-46,w-20,17,"Send offer",DuOsButton.Style.PRIMARY,()->{
            NetworkManager.sendToServer(HatsNetwork.SEND_TRADE_OFFER,PacketSendTradeOffer.encode(target,units(offered),units(requested)));
            String recipient=playerName(target,targetName);
            closeBuilder();show(Page.PEOPLE);requestNearby();status="Offer sent to "+recipient;
        });
    }
    private void respond(boolean accept){
        var offer=ClientTradeState.getIncomingOffer(offerId);
        if(offer==null || System.currentTimeMillis()-offer.createdAtClientMs>=TradeOffer.EXPIRY_MS){show(Page.INBOX);status="Offer expired";return;}
        NetworkManager.sendToServer(HatsNetwork.RESPOND_TRADE_OFFER,PacketRespondTradeOffer.encode(offerId,accept));
        ClientTradeState.removeIncomingOffer(offerId);show(Page.INBOX);status=accept?"Accept requested":"Offer declined";
    }
    @Override void contents(GuiGraphics g,int mx,int my){
        if(page==Page.LINE)g.drawWordWrap(font,Component.literal(selectedLine),x+10,y+38,w-20,DuOsTheme.PAPER);
        if(page==Page.PEOPLE && ClientTradeState.getNearby().isEmpty())label(g,10,57,ClientTradeState.isNearbyReceived()?"No players in range":"Looking for nearby players",DuOsTheme.MUTED);
        if(page==Page.INBOX && ClientTradeState.getIncomingOffers().isEmpty())label(g,10,57,"No trade offers",DuOsTheme.MUTED);
        if(page==Page.ITEM)label(g,10,34,"Selected "+item.count+" of "+available.count,DuOsTheme.MINT);
        if(page==Page.REVIEW)label(g,10,35,"Trade with "+playerName(target,targetName),DuOsTheme.MINT);
        if(page==Page.INCOMING){
            var o=ClientTradeState.getIncomingOffer(offerId);if(o==null)return;
            long left=Math.max(0,TradeOffer.EXPIRY_MS-(System.currentTimeMillis()-o.createdAtClientMs))/1000;
            label(g,10,35,playerName(o.senderUuid,o.senderName)+"  ·  "+String.format(Locale.ROOT,"%d:%02d",left/60,left%60),DuOsTheme.MINT);
        }
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==257 && search!=null && search.isFocused()){query=search.getValue();first=0;rebuildWidgets();return true;}
        return super.keyPressed(key,scan,mods);
    }
}

