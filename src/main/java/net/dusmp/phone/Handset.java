package net.dusmp.phone;

import com.google.gson.*;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class Handset {
    private static final net.minecraft.resources.ResourceLocation HOTBAR =
            net.minecraft.resources.ResourceLocation.withDefaultNamespace("hud/hotbar");
    private static final net.minecraft.resources.ResourceLocation SELECTION =
            net.minecraft.resources.ResourceLocation.withDefaultNamespace("hud/hotbar_selection");
    static final Minecraft mc=Minecraft.getInstance();
    static final KeyMapping equip=new KeyMapping("key.dusmp_phone.equip",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_0,"key.categories.dusmp_phone");
    static final KeyMapping chatShortcut = new KeyMapping("key.dusmp_phone.chat",
            net.neoforged.neoforge.client.settings.KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_T, "key.categories.dusmp_phone");
    static final Wire.Assembly response=new Wire.Assembly();
    static final ConversationReads privateReads=new ConversationReads();
    static final Map<UUID,Consumer<JsonObject>> pending=new HashMap<>();
    private static final ArrayDeque<Runnable> waiting=new ArrayDeque<>();
    private static boolean equipped;
    private static final Set<UUID> visible=new HashSet<>();
    private static net.minecraft.client.player.LocalPlayer owner;
    private static int previous, unread;
    static int quackUnread;
    private static long quackSeq=-1;
    private static long deadline;
    private static long globalSeq=-1,teamSeq=-1;
    private static long privateSeq=-1;
    private static String team="",teamName="";
    static String myNumber="",myName="";
    private static long lastServiceReply;
    static int signalBars(){
        if(!supportsPhone() || mc.player==null || lastServiceReply==0 || System.nanoTime()-lastServiceReply>30_000_000_000L)return 0;
        var info=mc.getConnection().getPlayerInfo(mc.player.getUUID());
        int ping=info==null?0:info.getLatency();
        return ping<150?3:ping<450?2:1;
    }
    static boolean silent;
    private static boolean hatsIntegrated;

    static void openHats(PhoneScreen parent){
        if(hatsIntegrated){HatsAppScreen.open(parent);return;}
        mc.setScreen(new net.minecraft.client.gui.screens.AlertScreen(
                ()->mc.setScreen(parent),Component.literal("Hats setup"),
                Component.literal("Your profile loaded the standalone Hats Renewed jar. Disable it in the modpack and restart Minecraft to use the Hats app.")));
    }
    static void toggleSilent(){
        silent=!silent;if(silent)PhoneSounds.stop();else PhoneSounds.effect("key");PhonePreferences.SILENT.set(silent);PhonePreferences.SPEC.save();
    }
    static final Deque<ContactCards.Card> cards=new ArrayDeque<>();
    private static String lastHudTab="global";
    private static boolean supportsPhone(){return mc.getConnection()!=null && mc.getConnection().hasChannel(Wire.Frame.TYPE);}
    static void rememberHudTab(String tab){lastHudTab=tab;}
    static String teamAudience(){return team;}
    static String teamName(){return teamName;}
    static void shown(UUID id,boolean held){if(held)visible.add(id);else visible.remove(id);}
    public static boolean showing(net.minecraft.world.entity.LivingEntity entity){
        return entity instanceof net.minecraft.world.entity.player.Player && (entity==mc.player?equipped:visible.contains(entity.getUUID()));
    }
    public static net.minecraft.world.item.ItemStack stack(){return PhoneMod.PHONE.toStack();}
    private static void syncEquip(){
        if(mc.getConnection()!=null && mc.getConnection().hasChannel(HeldPhones.Select.TYPE)){
            if(equipped)mc.getConnection().send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(previous));
            PacketDistributor.sendToServer(new HeldPhones.Select(equipped?previous:-1));
        }
    }
    private static void equip(boolean held){equipped=held;syncEquip();}
    static boolean hasNotification(){return unread>0 || quackUnread>0 || !cards.isEmpty();}
    public static void lookupDisplayName(UUID player,Consumer<String> found){
        if(!supportsPhone())return;
        var players=new JsonArray();players.add(player.toString());
        var query=new JsonObject();query.add("players",players);
        request("player_names",query,result->{
            if(!result.has("names"))return;
            String name=PhoneScreen.str(result.getAsJsonObject("names"),player.toString());
            if(!name.isBlank())found.accept(name);
        });
    }
    static void receiveCard(ContactCards.Card card) {
        var q = new JsonObject();
        q.addProperty("number",card.number());
        request("card_name",q,r->{
            String name=PhoneScreen.str(r,"name");
            addCard(new ContactCards.Card(name.isBlank()?card.name():name,card.number()));
        });
    }
    private static void addCard(ContactCards.Card card) {
        cards.removeIf(old->old.number().equals(card.number()));
        while(cards.size()>=12)cards.removeLast();
        cards.addFirst(card);
        notify(card.name()+" offered a contact card · open Contacts");
    }
    static void install(IEventBus mod) {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(IdentityScreen::registerCommands);
        mod.addListener((RegisterKeyMappingsEvent e)->{e.register(equip);e.register(chatShortcut);});
        Calls.registerKeys(mod);
        var bus=NeoForge.EVENT_BUS;
        Voice.install(bus);
        PhoneWindow.install(bus);
        mod.addListener((net.neoforged.fml.event.config.ModConfigEvent.Loading e)->{if(e.getConfig().getSpec()==PhonePreferences.SPEC)mc.execute(PhoneWindow::loadPreferences);});
        mod.addListener((net.neoforged.fml.event.config.ModConfigEvent.Reloading e)->{if(e.getConfig().getSpec()==PhonePreferences.SPEC)mc.execute(PhoneWindow::loadPreferences);});
        // A top-level upstream Hats jar takes precedence over NeoForge's nested fork.
        // Resolve its marker before loading the class which implements the fork-only interface.
        try {
            Class.forName("me.guivnf.mods.hats.client.DuOsHats$Screens",false,Handset.class.getClassLoader());
            HatAppBindings.install();
            hatsIntegrated=true;
        } catch (ClassNotFoundException standaloneHats) {
            com.mojang.logging.LogUtils.getLogger().warn("Standalone Hats Renewed selected. Disable its separate jar to enable the DuOS Hats app.");
        }
        PassiveChat.install(bus);
        bus.addListener(net.neoforged.bus.api.EventPriority.LOWEST,CameraScreen::adjustFov);
        bus.addListener(CameraScreen::movement);
        bus.addListener((RenderGuiEvent.Pre e)->{if(mc.screen instanceof CameraScreen camera && camera.live())e.setCanceled(true);});
        bus.addListener((ClientTickEvent.Post e)->tick());
        bus.addListener((ClientPlayerNetworkEvent.LoggingIn e)->silent=PhonePreferences.SILENT.get());
        bus.addListener((ClientPlayerNetworkEvent.LoggingOut e)->{
            privateReads.clear();
            equipped=false;owner=null;visible.clear(); pending.clear(); waiting.clear(); cards.clear(); unread=0;quackUnread=0;quackSeq=-1; myNumber="";myName="";lastServiceReply=0;globalSeq=teamSeq=privateSeq=-1;team="";teamName="";lastHudTab="global"; HomePhoto.clearSession(); PhoneScreen.clearSession(); Calls.reset();
        });
        bus.addListener((InputEvent.MouseScrollingEvent e)->{
            if (mc.screen!=null || mc.player==null || !supportsPhone() || e.getScrollDeltaY()==0) return;
            int slot=mc.player.getInventory().selected;
            if (equipped) {
                mc.player.getInventory().selected=e.getScrollDeltaY()<0 ? 0 : 8;
                equip(false); e.setCanceled(true);
            } else if (slot==8 && e.getScrollDeltaY()<0 || slot==0 && e.getScrollDeltaY()>0) {
                previous=slot; equip(true); e.setCanceled(true);
            }
        });
        bus.addListener((ClientTickEvent.Pre e)->{
            boolean shortcut = chatShortcut.consumeClick();
            if (mc.screen == null && mc.player != null && supportsPhone()) {
                boolean vanillaChat = mc.options.keyChat.consumeClick();
                if(mc.options.keyCommand.consumeClick())mc.setScreen(new SystemChatScreen(lastHudTab,"/"));
                else if (shortcut || vanillaChat) PhoneScreen.chat(lastHudTab);
            }
            if(equipped && mc.screen==null) {
                while(mc.options.keyDrop.consumeClick()) { }
                while(mc.options.keySwapOffhand.consumeClick()) { }
            }
        });
        bus.addListener((InputEvent.Key e)->{
            if(!equipped || mc.screen!=null || e.getAction()!=GLFW.GLFW_PRESS || !supportsPhone())return;
            for(var slot:mc.options.keyHotbarSlots)if(slot.matches(e.getKey(),e.getScanCode())){
                equip(false);break;
            }
        });
        bus.addListener((InputEvent.InteractionKeyMappingTriggered e)->{
            if (mc.player==null || mc.screen!=null || !supportsPhone()) return;
            boolean camera=camera();
            if (equipped || (camera && e.isUseItem())) {
                e.setCanceled(true); e.setSwingHand(false);
                if (e.isUseItem()) {
                    if(equipped && mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit
                            && hit.getEntity() instanceof net.minecraft.world.entity.player.Player other) {
                        request("home",new JsonObject(),r->{
                            if(r.has("number"))PacketDistributor.sendToServer(new ContactCards.Offer(other.getUUID()));
                            else notify("Phone network unavailable");
                        });
                    } else if(camera && !equipped)CameraScreen.openPhysical();
                    else open("Home");
                }
            }
        });
        bus.addListener((RenderGuiEvent.Post e)->{
            if (mc.player==null || mc.options.hideGui || mc.player.isSpectator() || !supportsPhone()) return;
            var g=e.getGuiGraphics();
            int x=g.guiWidth()/2+97, y=g.guiHeight()-22;
            // Keep space for the mirrored vanilla offhand slot on left-handed players.
            if (mc.player.getMainArm()==net.minecraft.world.entity.HumanoidArm.LEFT && !mc.player.getOffhandItem().isEmpty()) x+=30;
            // Both outer edges come from the active pack. Fill the printed key area with the same slot's interior.
            g.blitSprite(HOTBAR,182,22,0,0,x,y,11,22);
            g.blitSprite(HOTBAR,182,22,171,0,x+11,y,11,22);
            g.blitSprite(HOTBAR,182,22,171,4,x+11,y+11,8,7);
            if(equipped)g.blitSprite(SELECTION,x-1,y-1,24,23);
            if(hasNotification())DuOsTheme.notification(g,x+2,y+2,18);
            else g.renderItem(PhoneMod.PHONE.toStack(),x+3,y+3);
            DuOsTheme.badge(g,x+23,y-4,unread+quackUnread);
        });
        bus.addListener((RenderHandEvent e)->{
            if (!equipped || e.getHand()!=InteractionHand.MAIN_HAND || mc.player==null || !supportsPhone()) return;
            e.setCanceled(true);
            PhoneGrip.draw(e,mc.player);
        });
        bus.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,ScreenEvent.Opening.class,e->{
            if(!supportsPhone() || !(e.getNewScreen() instanceof ChatScreen raw))return;
            if(raw.getClass()!=ChatScreen.class && !raw.getClass().getName().equals("com.hrznstudio.emojiful.gui.EmojifulChatScreen"))return;
            String initial=((net.dusmp.phone.mixin.ChatInputView)raw).dusmpPhone$initial();
            e.setNewScreen(initial.startsWith("/")?new SystemChatScreen(lastHudTab,initial):PhoneScreen.chatEntry(lastHudTab,initial));
        });
    }
    static boolean camera() {
        return !equipped && mc.player!=null && net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getKey(mc.player.getMainHandItem().getItem()).toString().equals("camerapture:camera");
    }
    static void open(String screen) {
        if(mc.screen==null)HomePhoto.beginOpening();
        mc.setScreen(new PhoneScreen(screen));
    }
    static void notify(String text) {
        if (mc.player!=null) mc.player.displayClientMessage(Component.literal(text),true);
    }
    static void tick() {
        if (mc.player==null) return;
        if(!supportsPhone()){
            equipped=false;owner=null;visible.clear();
            while(equip.consumeClick()){}
            return;
        }
        // Initial tracking updates can arrive before the first tick of this player or its replacement.
        if(owner!=mc.player){owner=mc.player;if(equipped)syncEquip();}
        if (!pending.isEmpty() && System.currentTimeMillis()>deadline) {
            var callbacks=List.copyOf(pending.values()); pending.clear();
            callbacks.forEach(c->c.accept(Backend.failure("Phone request timed out")));
            if(pending.isEmpty() && !waiting.isEmpty())waiting.removeFirst().run();
        }
        while (equip.consumeClick()) {
            if (equipped) mc.player.getInventory().selected=previous;
            else previous=mc.player.getInventory().selected;
            equip(!equipped);
        }
        if (equipped && mc.player.getInventory().selected!=previous) equip(false);
        if(idle())privateReads.tick(System.nanoTime(),Handset::request);
    }
    static void pulse(Runnable complete){
        var q=new JsonObject();q.addProperty("watch",true);q.addProperty("globalSeq",globalSeq);
        q.addProperty("team",team);q.addProperty("teamSeq",teamSeq);
        q.addProperty("privateAlertAfter",privateSeq);
        var open=PhoneScreen.visible(mc.screen);
        var history=open==null?null:open.pollHistory();
        PhonePoll.send(q,history,Handset::request,Calls.observer(),r->{
            if(!r.has("events") || mc.player==null)return;
            int count=r.get("unread").getAsInt();
            boolean sound=r.has("privateAlert")?r.get("privateAlert").getAsBoolean():globalSeq>=0 && count>unread;
            if(r.has("privateSeq"))privateSeq=Math.max(privateSeq,r.get("privateSeq").getAsLong());
            var current=PhoneScreen.visible(mc.screen);
            int oldQuack=quackUnread;
            boolean quackAlert=quackUpdate(r,true);
            if(current!=null){
                if(count!=unread)current.unreadChanged();
                if(oldQuack!=quackUnread || quackAlert)current.quackChanged(r);
            }
            if(quackAlert){
                var tag=r.getAsJsonObject("quackLatest");
                mc.gui.setOverlayMessage(Component.literal(PhoneScreen.str(tag,"name")+" tagged you on Quack"),false);
                sound=true;
            }
            unread=count;myNumber=PhoneScreen.str(r,"number");myName=PhoneScreen.str(r,"myName");
            globalSeq=r.get("globalSeq").getAsLong();teamSeq=r.get("teamSeq").getAsLong();team=PhoneScreen.str(r,"team");
            teamName=PhoneScreen.str(r,"teamName");
            if(current!=null)current.teamChanged(team,teamName);
            for(var entry:r.getAsJsonArray("events")){
                var row=entry.getAsJsonObject();
                if(PhoneScreen.str(row,"audience").equals("global"))PassiveChat.global(row);
                else if(PhoneScreen.str(row,"audience").equals("team") && !(current!=null && current.readingTeam())){
                    mc.gui.getChat().addMessage(PassiveChat.teamMessage(row));
                }
            }
            if(sound)PhoneSounds.notifyMessage();
        },complete);
    }
    /** A first poll restores unread badges quietly. Later polls announce each new sequence once. */
    static boolean quackUpdate(JsonObject result,boolean pulse){
        if(!result.has("quackUnread"))return false;
        quackUnread=Math.max(0,result.get("quackUnread").getAsInt());
        if(!pulse)return false;
        var latest=result.get("quackLatest");
        long seq=latest!=null && latest.isJsonObject()?latest.getAsJsonObject().get("seq").getAsLong():0;
        boolean fresh=quackSeq>=0 && seq>quackSeq;
        quackSeq=Math.max(quackSeq,seq);
        return fresh;
    }
    static boolean idle() { return pending.isEmpty(); }
    static void request(String action,JsonObject params,Consumer<JsonObject> callback) {
        if (!pending.isEmpty()) {
            if(waiting.size()<8)waiting.addLast(()->request(action,params,callback));
            else callback.accept(Backend.failure("Phone is busy; try again"));
            return;
        }
        if (mc.getConnection()==null || !mc.getConnection().hasChannel(Wire.Frame.TYPE)) {
            callback.accept(Backend.failure("Phone network unavailable here"));return;
        }
        UUID id=UUID.randomUUID();
        params.addProperty("action",action);
        if (!params.has("op")) params.addProperty("op",id.toString());
        if (action.equals("upload") || action.equals("save") || action.equals("unsave")) {
            pending.put(id, reply -> {
                HomePhoto.galleryChanged(action,params,reply);
                callback.accept(reply);
            });
        } else pending.put(id,callback);
        deadline=System.currentTimeMillis()+25000;
        try {Wire.send(id,params.toString(),PacketDistributor::sendToServer);}
        catch (RuntimeException error) { pending.remove(id); callback.accept(Backend.failure("Transfer exceeds phone limit")); }
    }
    static void receive(Wire.Frame f) {
        if (!pending.containsKey(f.id())) return;
        String body=response.accept(f);
        if (body==null) return;
        var callback=pending.remove(f.id());
        var reply=JsonParser.parseString(body).getAsJsonObject();
        if(!reply.has("error"))lastServiceReply=System.nanoTime();
        callback.accept(reply);
        if(pending.isEmpty() && !waiting.isEmpty())waiting.removeFirst().run();
    }
}
