package net.dusmp.phone;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import net.dusmp.phone.mixin.ChatHistoryView;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Style;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/** Projects the existing client chat history. Commands, signed records and relay admission stay with Minecraft. */
final class PassiveChat {
    private static final Set<String> CONTROLS=Set.of("dusmp.media.update","dusmp.identity.snapshot","dusmp.identity.delta","dusmp.chat.state");
    private static List<GuiMessage> previous=List.of();
    private static final IdentityHashMap<GuiMessage,Long> times=new IdentityHashMap<>();
    private static final IdentityHashMap<ClientChatReceivedEvent.System,GuiMessage> beforeRelay=new IdentityHashMap<>();
    private static final IdentityHashMap<Component,Entry> cache=new IdentityHashMap<>();
    private static final LinkedHashMap<String,Delivery> deliveries=new LinkedHashMap<>();
    private static final class Delivery{Component nativeLine,fallback;JsonObject data,arrival;long received;boolean listed;}
    private static Delivery delivery(String id){
        Delivery result=deliveries.computeIfAbsent(id,key->new Delivery());
        if(deliveries.size()>256)deliveries.remove(deliveries.keySet().iterator().next());
        return result;
    }
    // History, watched pulses and the network companion can arrive in any order for the same stable ID.
    // Some compatible service versions omit presentation fields. Never borrow another sender's badge.
    private static JsonObject withBadge(JsonObject row,JsonObject previous){
        if(previous==null || ChatSender.teamRgb(previous)<0 || ChatSender.teamRgb(row)>=0)return row;
        String oldTag=PhoneScreen.str(previous,"senderTeam"),tag=PhoneScreen.str(row,"senderTeam");
        if(oldTag.isBlank() || (row.has("senderTeam") && !tag.equals(oldTag)))return row;
        var merged=row.deepCopy();
        merged.add("senderTeam",previous.get("senderTeam"));merged.add("teamColor",previous.get("teamColor"));
        return merged;
    }
    private static JsonObject canonical(Delivery receipt,JsonObject row){
        row=withBadge(withBadge(row,receipt.data),receipt.arrival);
        if(PhoneScreen.str(row,"displayName").isBlank() && receipt.arrival!=null && !PhoneScreen.str(receipt.arrival,"displayName").isBlank()){
            row=row.deepCopy();row.add("displayName",receipt.arrival.get("displayName"));
        }
        if(!row.equals(receipt.data)){
            receipt.data=row;
            if(receipt.nativeLine!=null)cache.put(receipt.nativeLine,new Entry(receipt.nativeLine,row,""));
            if(receipt.fallback!=null)cache.put(receipt.fallback,new Entry(receipt.fallback,row,""));
        }
        return row;
    }
    private static JsonObject envelope(JsonObject data,String id){
        var row=data.deepCopy();String mcName=PhoneScreen.str(data,"minecraftName"),display=PhoneScreen.str(data,"displayName");
        boolean discord=PhoneScreen.str(row,"source").equalsIgnoreCase("discord");
        row.addProperty("name",discord || mcName.isBlank()?display:mcName);
        row.addProperty("author",discord?"discord:"+PhoneScreen.str(row,"discordId"):PhoneScreen.str(row,"uuid"));
        row.addProperty("id",id);row.addProperty("created",System.currentTimeMillis());
        return row;
    }
    private static final PhoneThumbs thumbnails=new PhoneThumbs();
    private static Component newest;
    private static int unseen;
    private static boolean observed;

    static void install(IEventBus bus){
        bus.addListener(PassiveChat::layer);
        bus.addListener((ClientTickEvent.Post event)->{if(Calls.supported() && observeHistory())redrawNative();});
        bus.addListener(EventPriority.HIGHEST,true,ClientChatReceivedEvent.System.class,event->{
            if(!event.isCanceled() && !event.isOverlay() && key(event.getMessage()).equals("dusmp.network.message") && Calls.supported()){
                var history=history();beforeRelay.put(event,history.isEmpty()?null:history.getFirst());
            }
        });
        bus.addListener(EventPriority.LOWEST,true,ClientChatReceivedEvent.System.class,PassiveChat::relayed);
        bus.addListener((ClientPlayerNetworkEvent.LoggingOut event)->{previous=List.of();times.clear();beforeRelay.clear();cache.clear();deliveries.clear();thumbnails.clear();newest=null;unseen=0;observed=false;});
    }
    /** Optional companion cache. Resolve its stable event ID even if its HIGHEST listener ran first. */
    private static final class Companion {
        static final java.util.Map<?,?> records=records();
        private static java.util.Map<?,?> records(){
            try{
                var type=Class.forName("net.dusmp.chattabs.media.NetworkFeatures",false,PassiveChat.class.getClassLoader());
                var field=type.getDeclaredField("components");
                return field.trySetAccessible() && field.get(null) instanceof java.util.Map<?,?> map?map:null;
            }catch(ReflectiveOperationException | LinkageError | SecurityException unavailable){return null;}
        }
    }
    private static void relayed(ClientChatReceivedEvent.System event){
        boolean observedBefore=beforeRelay.containsKey(event);
        var before=beforeRelay.remove(event);
        if(event.isOverlay() || !(event.getMessage().getContents() instanceof TranslatableContents t)
                || !t.getKey().equals("dusmp.network.message") || t.getArgs().length!=1 || !Calls.supported())return;
        try{
            var data=JsonParser.parseString(arg(t.getArgs()[0])).getAsJsonObject();
            String id=PhoneScreen.str(data,"eventId");if(id.isEmpty())return;
            var receipt=delivery(id);
            var chat=Handset.mc.gui.getChat();List<GuiMessage> history=((ChatHistoryView)chat).dusmpPhone$history();
            Component nativeLine=event.getMessage();
            if(event.isCanceled()){
                if(receipt.nativeLine!=null)return;
                if(Companion.records!=null){
                    if(!(Companion.records.get(id) instanceof Component exact) || history.stream().noneMatch(m->m.content()==exact))return;
                    nativeLine=exact;
                }else{
                    if(!observedBefore || history.isEmpty() || history.getFirst()==before)return;
                    var latest=history.getFirst().content();var parts=latest.getSiblings();
                    if(parts.size()!=3 || !parts.get(0).getString().strip().equalsIgnoreCase("["+PhoneScreen.str(data,"source")+"]")
                            || !parts.get(1).getString().equals(PhoneScreen.str(data,"displayName")+": "))return;
                    nativeLine=latest;
                }
            }
            if(!event.isCanceled() && receipt.nativeLine!=null && history.stream().anyMatch(m->m.content()==receipt.nativeLine)){
                // A compatible client without the network companion may receive a retried envelope.
                event.setCanceled(true);return;
            }
            if(receipt.fallback!=null && receipt.fallback!=nativeLine){
                if(history.removeIf(m->m.content()==receipt.fallback))chat.rescaleChat();
                cache.remove(receipt.fallback);receipt.fallback=null;
            }
            receipt.nativeLine=nativeLine;
            receipt.arrival=envelope(data,id);receipt.received=System.currentTimeMillis();
            var row=receipt.data==null?receipt.arrival:canonical(receipt,receipt.data);
            cache.put(nativeLine,new Entry(nativeLine,row,""));
            redrawGlobal();
        }catch(RuntimeException malformed){/* Preserve the packet's readable fallback. */}
    }
    static void global(JsonObject row){
        String id=PhoneScreen.str(row,"id");if(id.isEmpty())return;
        var receipt=delivery(id);row=canonical(receipt,row);receipt.received=System.currentTimeMillis();redrawGlobal();
        if(receipt.nativeLine!=null || receipt.fallback!=null)return;
        String body=PhoneScreen.str(row,"text"),kind=PhoneScreen.str(row,"type");
        receipt.fallback=Component.translatableWithFallback("dusmp.phone.global_message","%s: %s",ChatSender.heading(row),
            body+(kind.isEmpty()?"":" ["+kind+"]"));
        cache.put(receipt.fallback,new Entry(receipt.fallback,receipt.data,""));Handset.mc.gui.getChat().addMessage(receipt.fallback);
    }
    static List<JsonObject> withArrivals(List<JsonObject> history){
        List<JsonObject> displayed=history;
        for(int i=0;i<history.size();i++){
            var row=history.get(i);String id=PhoneScreen.str(row,"id");if(id.isEmpty())continue;
            var received=delivery(id);received.listed=true;
            var merged=canonical(received,row);
            if(merged!=row){if(displayed==history)displayed=new ArrayList<>(history);displayed.set(i,merged);}
        }
        var extra=new ArrayList<JsonObject>();long now=System.currentTimeMillis();
        for(var receipt:deliveries.values()){
            if(receipt.listed || now-receipt.received>90_000)continue;
            JsonObject row=receipt.data!=null?receipt.data:receipt.arrival;if(row!=null)extra.addFirst(row);
        }
        if(extra.isEmpty())return displayed;
        extra.addAll(displayed);return extra;
    }
    static void reactions(String id,com.google.gson.JsonArray values){
        var receipt=deliveries.get(id);
        if(receipt!=null){
            var source=receipt.data!=null?receipt.data:receipt.arrival;
            if(source!=null && !values.equals(source.get("reactions"))){
                var updated=source.deepCopy();updated.add("reactions",values);canonical(receipt,updated);
            }
        }
        for(var cached:cache.entrySet()){
            var entry=cached.getValue();
            if(entry.team.isEmpty() || entry.data==null || !id.equals(PhoneScreen.str(entry.data,"id")) || values.equals(entry.data.get("reactions")))continue;
            var updated=entry.data.deepCopy();updated.add("reactions",values);cached.setValue(new Entry(entry.original,updated,entry.team));
        }
    }
    private static void redrawGlobal(){
        var open=PhoneScreen.visible(Handset.mc.screen);if(open!=null)open.relayArrived();
    }
    private static List<GuiMessage> history(){return ((ChatHistoryView)Handset.mc.gui.getChat()).dusmpPhone$history();}
    private static String key(Component message){return message.getContents() instanceof TranslatableContents t?t.getKey():"";}
    static boolean control(Component message){return CONTROLS.contains(key(message));}
    static boolean network(Component message){
        var entry=cache.get(message);
        return (entry!=null && (entry.data!=null || !entry.team.isEmpty())) || switch(key(message)){
            case "dusmp.network.message","dusmp.phone.global_message","dusmp.phone.team_message"->true;
            default->teamMarked(message);
        };
    }
    private static boolean teamMarked(Component message){
        return message.visit((style,text)->"slate_teams:chat".equals(style.getInsertion())?java.util.Optional.of(true):java.util.Optional.empty(),Style.EMPTY).isPresent();
    }
    private static void redrawNative(){
        var open=PhoneScreen.visible(Handset.mc.screen);if(open!=null)open.nativeHistoryChanged();
    }
    private static boolean observeHistory(){
        var current=history();
        if(current.size()==previous.size()){
            boolean same=true;
            for(int i=0;i<current.size();i++)if(current.get(i)!=previous.get(i)){same=false;break;}
            if(same)return false;
        }
        var keep=new IdentityHashMap<Component,Boolean>();
        var next=new IdentityHashMap<GuiMessage,Long>();
        long now=System.currentTimeMillis();int tick=Handset.mc.gui.getGuiTicks();
        for(var row:current){
            int age=Math.max(0,tick-row.addedTime());
            next.put(row,times.getOrDefault(row,now-age*50L));keep.put(row.content(),true);
            cache.computeIfAbsent(row.content(),m->decode(m,age));
        }
        times.clear();times.putAll(next);cache.keySet().removeIf(k->!keep.containsKey(k));previous=List.copyOf(current);
        return true;
    }

    record Line(JsonObject row,Component component,List<FormattedCharSequence> text,long time){
        static Line rich(JsonObject row){return new Line(row,null,List.of(),row.has("created")?row.get("created").getAsLong():0);}
        boolean groups(Line newer){return row!=null && newer.row!=null && PhoneRow.group(row,newer.row);}
    }
    static List<Line> transcript(String thread,List<JsonObject> rows,long before,long upper,int width,int maxLines){
        observeHistory();
        var result=new ArrayList<Line>();
        for(var row:thread.equals("global") && before==0?withArrivals(rows):rows)result.add(Line.rich(row));
        long lower=rows.size()<25?Long.MIN_VALUE:Line.rich(rows.getLast()).time();
        var ids=new java.util.HashSet<String>();
        for(var line:result)ids.add(PhoneScreen.str(line.row(),"id"));
        for(var message:previous){
            Component component=message.content();var entry=cache.get(component);
            if(entry==null || control(component))continue;
            boolean matches=entry.team.isEmpty()?thread.equals("global"):thread.equals("team") && entry.team.equals(Handset.teamAudience());
            if(!matches)continue;
            long time=times.get(message);if(time<lower || time>=upper)continue;
            if(entry.data!=null){
                // An envelope may have been inserted directly by a mod, or be older than the notification window.
                String id=PhoneScreen.str(entry.data,"id");var receipt=deliveries.get(id);
                if(thread.equals("global") && (receipt==null || !receipt.listed) && !id.isEmpty() && ids.add(id))
                    result.add(new Line(entry.data,null,List.of(),time));
                continue;
            }
            if(key(component).equals("dusmp.phone.team_message") || component.getString().isBlank())continue;
            entry.size(width);
            for(int end=entry.lines.size();end>0;){
                int start=(end-1)/maxLines*maxLines;
                result.add(new Line(null,component,entry.lines.subList(start,end),time));end=start;
            }
        }
        // List.sort is stable: two packets delivered in the same game tick keep Minecraft's order.
        result.sort(java.util.Comparator.comparingLong(Line::time).reversed());
        return result;
    }
    private static Component knownNative(JsonObject row){
        var receipt=deliveries.get(PhoneScreen.str(row,"id"));return receipt==null?null:receipt.nativeLine;
    }
    static Component sender(JsonObject row,String name){
        var nativeLine=knownNative(row);
        if(nativeLine==null || nativeLine.getSiblings().size()!=3 || !key(nativeLine).isEmpty())return null;
        var sender=nativeLine.getSiblings().get(1);
        String display=PhoneScreen.str(row,"displayName");
        if(display.isBlank() || !sender.getString().equals(display+": "))return null;
        var result=Component.empty();int[] available={display.length()};
        sender.visit((style,text)->{
            int length=Math.min(available[0],text.length());
            if(length>0){result.append(Component.literal(text.substring(0,length)).setStyle(style));available[0]-=length;}
            return java.util.Optional.empty();
        },nativeLine.getStyle());
        if(name.equals(display))return result;
        if(name.startsWith(display+" ("))return result.append(Component.literal(name.substring(display.length())));
        return null;
    }
    static Component body(JsonObject row,Component fallback){
        var line=knownNative(row);if(line==null)return fallback;
        var parts=line.getSiblings();
        if(key(line).equals("dusmp.network.message") && !parts.isEmpty()){
            var body=Component.empty().append(fallback);parts.forEach(body::append);return body;
        }
        if(parts.size()!=3)return fallback;
        var nativeBody=parts.get(2);
        // Rich edits and voice/attachment captions come from the service. Only adopt matching original content.
        if(!nativeBody.getString().equals(PhoneScreen.str(row,"text")) || !PhoneScreen.str(row,"type").isBlank())return fallback;
        if(!nativeBody.getStyle().isEmpty() || !nativeBody.getSiblings().isEmpty() || !line.getStyle().isEmpty())
            return Component.empty().setStyle(line.getStyle()).append(nativeBody);
        return fallback;
    }
    static Component teamMessage(JsonObject row){
        String text=PhoneScreen.str(row,"text"),type=PhoneScreen.str(row,"type");
        if(!type.isEmpty())text="["+type+"] "+text;
        var details=row.deepCopy();if(PhoneScreen.str(details,"source").isBlank())details.addProperty("source","Team");
        var vanilla=Component.translatableWithFallback("dusmp.phone.team_message","%s: %s",ChatSender.heading(details),text);
        cache.put(vanilla,new Entry(vanilla,details,Handset.teamAudience()));return vanilla;
    }

    private static String arg(Object value){return value instanceof Component c?c.getString():String.valueOf(value);}
    private static JsonObject cardRow(Component body,Component nativeLine){
        // The companion replaces a vanilla history component in place when its media finishes loading.
        // Its new component retains an exact event-ID marker on the attachment, even for identical captions.
        for(var child:body.getSiblings()){
            String marker=child.getStyle().getInsertion();
            if(marker==null || !marker.startsWith("dusmp.card/"))continue;
            int end=marker.indexOf('/',11);if(end<12 || end>200)continue;
            try{
                String id=new String(java.util.Base64.getUrlDecoder().decode(marker.substring(11,end)),java.nio.charset.StandardCharsets.UTF_8);
                var receipt=deliveries.get(id);
                if(receipt!=null){receipt.nativeLine=nativeLine;return receipt.data!=null?receipt.data:receipt.arrival;}
            }catch(IllegalArgumentException invalid){/* A malformed marker leaves the ordinary chat line readable. */}
        }
        return null;
    }
    private static Entry decode(Component message,int age){
        JsonObject data=null;
        if(message.getContents() instanceof TranslatableContents t){
            var args=t.getArgs();
            if(t.getKey().equals("dusmp.network.message") && args.length==1){
                try{
                    var envelope=JsonParser.parseString(arg(args[0])).getAsJsonObject();
                    String id=PhoneScreen.str(envelope,"eventId");
                    if(!id.isBlank()){
                        var receipt=delivery(id);
                        if(receipt.arrival==null){
                            receipt.arrival=envelope(envelope,id);
                            if(envelope.has("attachments") && !envelope.getAsJsonArray("attachments").isEmpty() && PhoneScreen.str(receipt.arrival,"text").isBlank())
                                receipt.arrival.addProperty("text","[Attachment]");
                        }
                        if(receipt.nativeLine==null)receipt.nativeLine=message;
                        data=receipt.data!=null?receipt.data:receipt.arrival;
                    }
                }catch(RuntimeException malformed){/* Keep the original readable component. */}
            }
        }
        if(data==null && message.getSiblings().size()==3)data=cardRow(message.getSiblings().get(2),message);
        if(data!=null && !data.has("created"))data.addProperty("created",System.currentTimeMillis()-age*50L);
        boolean team=key(message).equals("dusmp.phone.team_message") || teamMarked(message);
        String audience=team?Handset.teamAudience():"";
        return new Entry(message,data,team && audience.isBlank()?"unconfirmed":audience);
    }
    private static final class Entry {
        final Component original;final JsonObject data;final String team;
        int width;List<FormattedCharSequence> lines;PhoneRow head,continuation;
        Entry(Component original,JsonObject data,String team){this.original=original;this.data=data;this.team=team;}
        void size(int w){
            if(width==w)return;width=w;
            if(data==null){lines=Handset.mc.font.split(original,w-8);return;}
            if(!data.has("created"))data.addProperty("created",System.currentTimeMillis());
            int height=Math.max(10,Math.min(3,PhoneRow.wrap(data,w-4).size())*Handset.mc.font.lineHeight+1);
            if(!PhoneScreen.str(data,"asset").isBlank() && !PhoneScreen.str(data,"type").equals("voice"))height=Math.max(height,24);
            height+=new MessageReactions(data,w-22).height();
            head=new PhoneRow(3,0,w-4,height+15,"Conversation","",data,false,thumbnails,()->{},null);
            continuation=new PhoneRow(3,0,w-4,height,"Conversation","",data,true,thumbnails,()->{},null);
        }
        int height(boolean grouped){return data==null?lines.size()*Handset.mc.font.lineHeight:(grouped?continuation:head).getHeight();}
        void paint(GuiGraphics g,int y,boolean grouped){
            if(data!=null){var row=grouped?continuation:head;row.setY(y);row.render(g,-1,-1,0);}
            else for(var line:lines){g.drawString(Handset.mc.font,line,4,y,ChatHudStyle.TEXT,false);y+=Handset.mc.font.lineHeight;}
        }
    }
    private static void layer(RenderGuiLayerEvent.Pre event){
        if(!event.getName().equals(VanillaGuiLayers.CHAT))return;
        var mc=Handset.mc;
        if(mc.player==null || mc.getConnection()==null || !mc.getConnection().hasChannel(Wire.Frame.TYPE))return;
        var chat=mc.gui.getChat();List<GuiMessage> history=((ChatHistoryView)chat).dusmpPhone$history();
        var open=PhoneScreen.visible(mc.screen);
        boolean reading=mc.screen instanceof ChatScreen || mc.screen instanceof SystemChatScreen || open!=null && open.chatHud();
        if(reading){
            newest=history.isEmpty()?null:history.getFirst().content();unseen=0;observed=true;
            if(!(mc.screen instanceof ChatScreen))event.setCanceled(true);
            return;
        }
        if(mc.screen!=null || mc.options.hideGui || mc.options.chatVisibility().get()==ChatVisiblity.HIDDEN
                || mc.getChatListener().queueSize()>0)return;
        if(history.isEmpty()){newest=null;unseen=0;observed=true;return;}
        event.setCanceled(true);
        float scale=Math.max(.1f,mc.options.chatScale().get().floatValue());
        int ticks=mc.gui.getGuiTicks(),w=(int)Math.floor(Math.min(mc.getWindow().getGuiScaledWidth()-4,chat.getWidth()+8)/scale);
        var rows=new ArrayList<Entry>();boolean counted=false;
        for(var row:history){
            int age=ticks-row.addedTime();if(age>=200 || rows.size()>=16)break;
            if(row.content()==newest)counted=true;
            Entry entry=cache.computeIfAbsent(row.content(),msg->decode(msg,age));
            if(control(row.content()) || !entry.team.isEmpty() && !entry.team.equals(Handset.teamAudience()))continue;
            if(!counted && observed && entry.data!=null)unseen=Math.min(99,unseen+1);
            entry.size(w);rows.add(entry);
        }
        newest=history.getFirst().content();observed=true;if(rows.isEmpty())return;
        int bottom=(int)((mc.getWindow().getGuiScaledHeight()-38)/scale),available=(int)(chat.getHeight()/scale),total=0;
        int[] heights=new int[rows.size()];boolean[] grouped=new boolean[rows.size()];
        for(int i=rows.size()-1;i>=0;i--){
            Entry e=rows.get(i);grouped[i]=e.data!=null && i+1<rows.size() && rows.get(i+1).data!=null && PhoneRow.group(rows.get(i+1).data,e.data);
            heights[i]=e.height(grouped[i]);total+=heights[i];
        }
        int h=Math.min(total+5,available),top=bottom-h;
        var g=event.getGuiGraphics();g.pose().pushPose();g.pose().scale(scale,scale,1);
        float opacity=mc.options.chatOpacity().get().floatValue()*.9f+.1f;
        int background=Math.clamp(Math.round(mc.options.textBackgroundOpacity().get().floatValue()*268),0,255);
        g.setColor(1,1,1,opacity*background/255f);ChatHudStyle.panel(g,2,top,w-2,bottom-top);g.setColor(1,1,1,opacity);
        g.enableScissor(1,top+1,w+1,bottom-1);
        int y=bottom-2;
        for(int i=0;i<rows.size() && y>top;i++){y-=heights[i];rows.get(i).paint(g,y,grouped[i]);}
        g.disableScissor();
        if(unseen>0){String label=unseen+" new";int wd=mc.font.width(label)+16;
            g.fill(5,bottom+3,5+wd,bottom+14,0xdd000000|(ChatHudStyle.accent()&0xffffff));ChatHudStyle.Icon.BUBBLE.draw(g,8,bottom+6,ChatHudStyle.TEXT);
            g.drawString(mc.font,label,17,bottom+5,ChatHudStyle.TEXT,false);
        }
        g.setColor(1,1,1,1);g.pose().popPose();
    }
}
