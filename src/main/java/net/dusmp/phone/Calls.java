package net.dusmp.phone;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

final class Calls {
    // The audio thread reads one immutable routing decision per packet.
    record Route(boolean joined, boolean privateMic, boolean ready, Set<UUID> connected, long validUntil,boolean releasing) {
        Route(boolean joined,boolean privateMic,boolean ready,Set<UUID> connected,long validUntil){
            this(joined,privateMic,ready,connected,validUntil,false);
        }
        boolean confirmed(){return ready && System.nanoTime()<validUntil;}
    }
    private static final Route IDLE=new Route(false,true,false,Set.of(),0);
    private static final Route CONNECTING=new Route(true,true,false,Set.of(),0);
    private static final Route RELEASING=new Route(false,true,false,Set.of(),0,true);
    private static volatile Route route=IDLE;
    private static volatile boolean securing;
    private static final KeyMapping accept=key("accept_call",GLFW.GLFW_KEY_Y);
    private static final KeyMapping decline=key("decline_call",GLFW.GLFW_KEY_N);
    static final KeyMapping returnCall=key("return_call",GLFW.GLFW_KEY_BACKSLASH);
    record Person(UUID uuid,String name,String state,boolean routed,boolean online) {
        boolean joined(){return state.equals("joined");}
        boolean ringing(){return online && state.equals("ringing");}
        String label(){
            if(!online || state.equals("offline"))return "Offline";
            if(ringing())return "Ringing";
            if(!joined())return "Not in call";
            if(!routed)return "Joining audio";
            return speaking(this)?"Speaking":"In call";
        }
    }
    private static List<Person> members=List.of();
    private static long mutation;
    private static boolean established;
    static String id="";
    private static String state="",names="";
    private static int clock;
    private static boolean changing,polling;
    private static long transferDeadline;
    private static String address="";
    private static long nextTone;
    private static long ringDeadline;
    private static KeyMapping key(String name,int code){
        return new KeyMapping("key.dusmp_phone."+name,InputConstants.Type.KEYSYM,code,"key.categories.dusmp_phone");
    }
    static void registerKeys(IEventBus mod){
        mod.addListener((RegisterKeyMappingsEvent e)->{e.register(accept);e.register(decline);e.register(returnCall);});
    }
    static Route route(){return securing ? CONNECTING : route;}
    static boolean supported(){
        return Handset.mc.player!=null && Handset.mc.getConnection()!=null && Handset.mc.getConnection().hasChannel(Wire.Frame.TYPE);
    }
    private static void clear(){
        if(state.equals("ringing"))PhoneSounds.stop();
        id="";state="";names="";members=List.of();CallActivity.reset();established=false;route=IDLE;transferDeadline=0;nextTone=0;ringDeadline=0;
    }
    static void reset(){
        boolean transferring=route.joined() || securing;
        mutation++;clear();changing=false;securing=false;polling=false;
        if(transferring){
            route=CONNECTING;state="reconnecting";established=true;transferDeadline=System.nanoTime()+45_000_000_000L;
        }
    }
    static void update(JsonObject data){
        if(!data.has("call"))return;
        boolean wasActive=active();
        String oldSummary=summary(),oldState=state;
        var oldMembers=members;
        String oldId=id;
        if(data.get("call").isJsonNull()){
            clear();
            if(data.has("releasing") && data.get("releasing").getAsBoolean())route=RELEASING;
        }
        else {
            id=data.get("call").getAsString();
            state=data.get("state").getAsString();
            var people=new HashSet<UUID>();
            var labels=new ArrayList<String>();
            var users=new ArrayList<Person>();
            for(var entry:data.getAsJsonArray("participants")){
                var person=entry.getAsJsonObject();
                boolean routed=person.has("routed") && person.get("routed").getAsInt()!=0;
                boolean online=!person.has("online") || person.get("online").getAsInt()!=0;
                users.add(new Person(UUID.fromString(person.get("person").getAsString()),person.get("name").getAsString(),
                        person.get("state").getAsString(),routed,online));
                if(person.get("state").getAsString().equals("joined")){
                    if(person.has("routed") && person.get("routed").getAsInt()!=0)
                        people.add(UUID.fromString(person.get("person").getAsString()));
                    labels.add(person.get("name").getAsString());
                }
            }
            if(data.has("unavailable"))for(var entry:data.getAsJsonArray("unavailable")){
                var p=entry.getAsJsonObject();String status=p.get("state").getAsString();
                users.add(new Person(UUID.fromString(p.get("person").getAsString()),p.get("name").getAsString(),status,false,!status.equals("offline")));
            }
            users.sort(java.util.Comparator.comparingInt(p->p.joined()?0:p.ringing()?1:2));
            members=List.copyOf(users);
            if(!oldId.equals(id) || !oldMembers.equals(members))CallActivity.roster(members,!oldId.equals(id));
            names=String.join(", ",labels);
            route=new Route(state.equals("joined"),data.get("private").getAsBoolean(),
                    data.has("routed") && data.get("routed").getAsBoolean(),Set.copyOf(people),
                    System.nanoTime()+5_000_000_000L);
            if(!oldId.isEmpty() && !oldId.equals(id))established=false;
            if(state.equals("joined") && route.confirmed() && Voice.connected())established=true;
            transferDeadline=0;
            if(state.equals("ringing") && !oldId.equals(id)){
                nextTone=0;ringDeadline=System.nanoTime()+30_000_000_000L;
            }
        }
        if(oldState.equals("ringing") && !state.equals("ringing"))PhoneSounds.stop();
        boolean peerAnswered=oldState.equals("joined") && members.stream().anyMatch(now->now.state.equals("joined")
                && oldMembers.stream().anyMatch(prior->prior.uuid.equals(now.uuid) && prior.state.equals("ringing")));
        if(state.equals("joined") && (oldState.equals("ringing") || peerAnswered))PhoneSounds.effect("answer");
        if(oldState.equals("joined") && state.isEmpty())PhoneSounds.effect("ended");
        CallBanner.stateChanged(wasActive);
        if((!oldSummary.equals(summary()) || !oldMembers.equals(members)) && Handset.mc.screen instanceof PhoneScreen phone)phone.refreshVoice();
    }
    static List<Person> members(){return members;}
    static boolean ringing(){return state.equals("ringing");}
    static boolean active(){return !state.isEmpty();}
    static boolean speaking(Person person){
        boolean local=Handset.mc.player!=null && Handset.mc.player.getUUID().equals(person.uuid());
        return person.joined() && person.routed() && route.confirmed()
                && (!local || !Voice.muted() && !Voice.voiceDisabled()) && CallActivity.speaking(person.uuid(),local);
    }
    static String bannerTitle(){
        if(ringing())return "Incoming call";
        int joined=0;
        boolean pending=false;
        for(var person:members){
            if(speaking(person) && !person.uuid().equals(Handset.mc.player.getUUID()))return person.name();
            if(person.joined())joined++;
            if(person.ringing())pending=true;
        }
        if(state.equals("joined") && pending && joined==1)return "Calling…";
        return route.confirmed() && Voice.connected()?(route.privateMic()?"Private call":"Open call"):established?"Reconnecting":"Joining audio";
    }
    static java.util.function.Consumer<JsonObject> observer(){
        long revision=mutation;
        return response->{if(revision==mutation && !changing)update(response);};
    }
    static String summary(){
        return switch(state){
            case "ringing" -> "Incoming call · "+names;
            case "joined" -> members.stream().anyMatch(p->p.state.equals("ringing")) && members.stream().filter(p->p.state.equals("joined")).count()==1
                ? "Calling…" : (route.confirmed() && Voice.connected()?"On call":established?"Reconnecting":"Joining audio")+(route.privateMic()?" · Private":" · Open");
            case "reconnecting" -> "Reconnecting";
            default -> "Start a call from a conversation";
        };
    }
    static void tick(ClientTickEvent.Post event){
        boolean yes=accept.consumeClick(), no=decline.consumeClick(),back=returnCall.consumeClick();
        var server=Handset.mc.getCurrentServer();
        String current=server==null?"":server.ip;
        if(transferDeadline!=0 && (System.nanoTime()>transferDeadline ||
                Handset.mc.player!=null && (!address.equals(current) || !supported())))clear();
        if(!supported())return;
        address=current;
        if(active() && back && Handset.mc.screen==null)Handset.open("Calls");
        if(state.equals("ringing") && System.nanoTime()>=ringDeadline){
            clear();CallBanner.stateChanged(true);
            if(Handset.mc.screen instanceof PhoneScreen phone)phone.refreshVoice();
        }
        if(state.equals("ringing")){
            if(Handset.mc.screen==null && !changing){
                if(yes)act("answer");else if(no)act("leave_call");
            }
            if(System.nanoTime()>=nextTone){
                PhoneSounds.ring();
                nextTone=System.nanoTime()+3_400_000_000L;
            }
        }
        if(++clock%8==0 && !changing && !polling && Handset.idle()){
            polling=true;
            Handset.pulse(()->polling=false);
        }
    }
    static void banner(RenderGuiEvent.Post event){
        if(Handset.mc.screen==null && !Handset.mc.options.hideGui)CallBanner.draw(event.getGuiGraphics(),false);
    }
    static void screenBanner(ScreenEvent.Render.Post event){
        if(CallBanner.shows(event.getScreen()))CallBanner.draw(event.getGuiGraphics(),true);
    }
    static void clickBanner(ScreenEvent.MouseButtonPressed.Pre event){CallBanner.click(event);}
    static void screenKey(ScreenEvent.KeyPressed.Pre event){
        if(!active() || !supported() || !(event.getScreen() instanceof net.minecraft.client.gui.screens.PauseScreen))return;
        int key=event.getKeyCode(),scan=event.getScanCode();
        if(returnCall.matches(key,scan)){event.setCanceled(true);Handset.open("Calls");}
        else if(ringing() && (accept.matches(key,scan) || decline.matches(key,scan))){
            event.setCanceled(true);act(accept.matches(key,scan)?"answer":"leave_call");
        }
    }
    static String answerKey(boolean yes){return (yes?accept:decline).getTranslatedKeyMessage().getString();}
    static void start(PhoneScreen screen,String thread){
        if(changing)return;
        if(active()){Handset.open("Calls");return;}
        screen.setStatus("Calling…");
        var q=new JsonObject();q.addProperty("thread",thread);
        request("dial",q,true,()->{if(Handset.mc.screen==screen)Handset.open("Calls");});
    }
    static void controls(PhoneScreen screen){

        if(id.isEmpty())return;
        boolean ringing=state.equals("ringing"),joined=state.equals("joined"),people=!members().isEmpty();
        int count=2+(joined?1:0)+(people?1:0);
        if(ringing)screen.socialAction("Accept call","Accept",SocialControl.Icon.CALL,0,count,()->act("answer"));
        else{
            boolean privateMic=route.privateMic();
            screen.socialAction(privateMic?"Microphone · Private → Open":"Microphone · Open → Private",privateMic?"Private":"Open",
                privateMic?SocialControl.Icon.PRIVATE_MIC:SocialControl.Icon.OPEN_MIC,0,count,()->act("audience"));
        }
        screen.socialAction(ringing?"Decline call":"Hang up",ringing?"Decline":"End",SocialControl.Icon.END,1,count,()->act("leave_call"));
        if(joined)screen.socialAction("Invite by number","Invite",SocialControl.Icon.INVITE,2,count,screen::inviteCall);
        if(people)screen.socialAction("People ("+members().size()+")","People",SocialControl.Icon.GROUP,count-1,count,screen::showCallMembers);
    }
    static void act(String action){
        if(changing||id.isEmpty())return;
        var q=new JsonObject();q.addProperty("call",id);q.addProperty("private",!route.privateMic());
        if(action.equals("leave_call") && state.equals("joined"))route=CONNECTING;
        request(action,q,action.equals("answer") || action.equals("audience") && !route.privateMic(),
                ()->{if(Handset.mc.screen instanceof PhoneScreen phone)phone.refreshVoice();});
    }
    private static void request(String action,JsonObject q,boolean secure,Runnable done){
        mutation++;changing=true;securing=secure;
        Handset.request(action,q,r->{
            changing=false;
            if(r.has("error")){
                // A missing response may follow a committed dial/answer. Obtain fresh state before sending audio.
                if(secure)route=CONNECTING;
                securing=false;
                String message=r.get("error").getAsString();
                Handset.notify(message);
                if(Handset.mc.screen instanceof PhoneScreen phone)phone.setStatus(message);
                return;
            }
            update(r);securing=false;done.run();
        });
    }
}
