package net.dusmp.probe;

import java.nio.file.Files;
import com.mojang.authlib.GameProfile;
import dev.architectury.networking.NetworkManager;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import me.guivnf.mods.hats.client.cache.ClientHatCache;
import me.guivnf.mods.hats.client.gui.ClientFavourites;
import me.guivnf.mods.hats.common.hat.HatPart;
import me.guivnf.mods.hats.common.hat.HatRegistry;
import me.guivnf.mods.hats.common.network.HatsNetwork;
import me.guivnf.mods.hats.common.network.packet.PacketIncomingTradeOffer;
import me.guivnf.mods.hats.common.trade.TradeOffer;
import me.guivnf.mods.hats.common.trade.TradeOfferStore;
import me.guivnf.mods.hats.common.world.HatsSavedData;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.lwjgl.glfw.GLFW;

/** Private retail-profile driver. This class is never included in the handset. */
@Mod(value="dusmp_handshake_probe",dist=Dist.CLIENT)
public class HatsPackCheck {
    private final String mode = System.getProperty("dusmp.hats.test", "seed");
    private final String world = System.getProperty("dusmp.hats.world", "HatsUpgradeQA");
    private CompletableFuture<?> pending;
    private int phase, ticks;
    private static final String TOP = "Top Hat";
    private static final String PEER = "HatsQAPeer";

    public HatsPackCheck() { NeoForge.EVENT_BUS.addListener(this::tick); }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (phase < 0 || mc.getOverlay() != null) return;
        try {
            if (phase == 0) {
                if (!(mc.screen instanceof TitleScreen) || ++ticks<100) return;
                if(mode.equals("duplicate")){
                    try {
                        Class.forName("me.guivnf.mods.hats.client.DuOsHats$Screens");
                        throw new IllegalStateException("Expected the standalone Hats library to win discovery");
                    } catch (ClassNotFoundException expected) { }
                    var phoneClass=Class.forName("net.dusmp.phone.PhoneScreen");
                    var open=Class.forName("net.dusmp.phone.Handset").getDeclaredMethod("openHats",phoneClass);
                    open.setAccessible(true);
                    open.invoke(null,new Object[]{null});
                    check(mc.screen instanceof net.minecraft.client.gui.screens.AlertScreen,"Standalone recovery screen");
                    finish(mc,"PASS full retail title screen with duplicate upstream Hats, actionable recovery screen on opening Hats");
                    return;
                }
                GLFW.glfwHideWindow(mc.getWindow().getWindow());
                GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),1188,1032);
                mc.options.guiScale().set(3);
                mc.resizeDisplay();
                next();
                if (mode.equals("seed")) {
                    GameRules rules = new GameRules();
                    rules.getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(1,null);
                    var settings = new LevelSettings(world,GameType.SURVIVAL,false,Difficulty.PEACEFUL,true,rules,WorldDataConfiguration.DEFAULT);
                    mc.createWorldOpenFlows().createFreshLevel(world,settings,new WorldOptions(47L,false,false),
                            r -> r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),mc.screen);
                } else {
                    mc.createWorldOpenFlows().openWorld(world,() -> mc.setScreen(new TitleScreen()));
                }
                return;
            }
            if (++ticks > 1050) throw new IllegalStateException("Timed out in step " + phase + ", " + mc.screen + ", " + labels(mc));
            if (mc.player == null || ticks < 20) return;
            if (phase == 1) {
                if (mc.screen != null) mc.setScreen(null);
                if (HatRegistry.get(TOP) == null) return;
                UUID uuid = mc.player.getUUID();
                var server = mc.getSingleplayerServer();
                pending = server.submit(() -> {
                    ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                    var saved = HatsSavedData.get(player.level());
                    var data = saved.getOrCreatePlayer(uuid);
                    if (mode.equals("seed")) {
                        HatPart top = HatRegistry.get(TOP).asHatPart(2);
                        top.colour[0]=0.25f;
                        top.accessories.getFirst().isShowing=true;
                        data.inventory.clear();
                        data.inventory.add(top);
                        data.tokens=37;
                        saved.equipHat(uuid,top.copy());
                        saved.setEntityHat(uuid,top.copy());
                        saved.setDirty();
                        server.saveEverything(true,true,false);
                    } else {
                        check(data.tokens==37 && data.inventory.size()==1 && data.inventory.getFirst().count==2,"Legacy collection");
                        check(data.equippedHat!=null && data.equippedHat.name.equals(TOP) && data.equippedHat.colour[0]==0.25f,"Legacy equipped colour");
                        check(data.equippedHat.accessories.getFirst().isShowing,"Legacy accessory");
                    }
                });
                next();
                return;
            }
            if (phase == 2) {
                if (!pending.isDone()) return;
                pending.join();
                if (mode.equals("seed")) {
                    if (!ClientFavourites.isFavourite(TOP)) ClientFavourites.toggle(TOP);
                    finish(mc,"PASS original 21.1.3 wrote world, equipped colour, accessory, favourite and two copies");
                    return;
                }
                if (ClientHatCache.getLocalInventory().isEmpty()) return;
                check(ClientFavourites.isFavourite(TOP),"Legacy favourite");
                check(ModList.get().getModContainerById("hats").orElseThrow().getModInfo().getVersion().toString().equals("21.1.3-mc1.21.1"),"Sync mod version");
                physical(mc,GLFW.GLFW_KEY_H);
                next();
                return;
            }
            exercise(mc);
        } catch (Throwable ex) {
            ex.printStackTrace();
            try { finish(mc,"FAIL step "+phase+" "+ex+" "+labels(mc)); } catch (Exception nested) { mc.stop(); }
        }
    }

    private static List<String> labels(Minecraft mc) {
        return mc.screen==null ? List.of() : mc.screen.children().stream().filter(AbstractButton.class::isInstance)
                .map(AbstractButton.class::cast).map(b -> b.getMessage().getString()).toList();
    }
    private static void press(Minecraft mc,String label) {
        var btn = mc.screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.getMessage().getString().equals(label)).findFirst().orElseThrow(() -> new IllegalStateException(label + " in " + labels(mc)));
        check(btn.active,"Inactive "+label);
        var screen=mc.screen;
        double x=btn.getX()+btn.getWidth()/2.0,y=btn.getY()+btn.getHeight()/2.0;
        check(screen.mouseClicked(x,y,0),"Click "+label);
        screen.mouseReleased(x,y,0);
    }
    private static void physical(Minecraft mc,int key) throws Exception {
        var dispatch=KeyboardHandler.class.getDeclaredMethod("keyPress",long.class,int.class,int.class,int.class,int.class);
        dispatch.setAccessible(true);
        for(int action:new int[]{GLFW.GLFW_PRESS,GLFW.GLFW_RELEASE})
            dispatch.invoke(mc.keyboardHandler,mc.getWindow().getWindow(),key,GLFW.glfwGetKeyScancode(key),action,0);
    }
    private static void check(boolean ok,String message) { if(!ok)throw new IllegalStateException(message); }
    private void next(){ System.out.println("HATS QA passed step "+phase);phase++;ticks=0; }
    private static void shot(Minecraft mc,String name) {
        Screenshot.grab(mc.gameDirectory,"duos-hats-"+name+".png",mc.getMainRenderTarget(),c->{});
    }
    private void finish(Minecraft mc,String message) throws Exception {
        Files.writeString(mc.gameDirectory.toPath().resolve("hats-result.txt"),message);
        System.out.println(message);
        phase=-1;
        mc.stop();
    }
    private void exercise(Minecraft mc) throws Exception {
        switch(phase){
            case 3 -> {
                check(mc.screen!=null && mc.screen.getClass().getSimpleName().equals("HatsAppScreen"),"H opens DuOS Hats");
                check(labels(mc).contains(TOP),"Owned hat visible");
                var search=(EditBox)mc.screen.children().stream().filter(EditBox.class::isInstance).findFirst().orElseThrow();
                search.setValue("unowned-shape");
                check(!labels(mc).contains(TOP),"Search filtered the collection");
                search.setValue("Top");
                shot(mc,"collection");
                press(mc,TOP);
            }
            case 4 -> {
                check(labels(mc).contains("Unfavourite"),"Old favourite reflected in detail");
                shot(mc,"preview");press(mc,"Take off");
            }
            case 5 -> {
                if(ClientHatCache.getEntityHat(mc.player.getUUID())!=null || !labels(mc).contains("Equip"))return;
                press(mc,"Colour");press(mc,"Glint off");press(mc,"Back");press(mc,"Equip");
            }
            case 6 -> {
                var worn=ClientHatCache.getEntityHat(mc.player.getUUID());
                if(worn==null || !worn.enchanted || !labels(mc).contains("Take off"))return;
                check(worn.colour[0]==0.25f && worn.accessories.getFirst().isShowing,"Equipped colour and accessory");
                press(mc,"Home");
            }
            case 7 -> {check(labels(mc).contains("Hats"),"Launcher tile");shot(mc,"phone");press(mc,"Hats");press(mc,"Tools");press(mc,"Placement");}
            case 8 -> {check(mc.screen.getClass().getSimpleName().equals("HatPlacementEditor"),"DuOS placement");shot(mc,"placement");press(mc,"Back");}
            case 9 -> {press(mc,"Launcher");check(labels(mc).contains("Random hat"),"Launcher ammunition");press(mc,"Random hat");}
            case 10 -> {press(mc,"Home");press(mc,"Hats");press(mc,"Trade");startTrade(mc);}
            case 11 -> {
                if (!pending.isDone())return;
                pending.join();
                if (!labels(mc).contains("Offers (1)"))return;
                press(mc,"Offers (1)");press(mc,PEER);
            }
            case 12 -> {shot(mc,"trade");press(mc,"Accept trade");}
            case 13 -> {
                if (ClientHatCache.getLocalInventory().stream().noneMatch(h -> h.name.equals(TOP) && h.count==3))return;
                var server=mc.getSingleplayerServer();
                UUID uuid=mc.player.getUUID();
                pending=server.submit(()->{
                    var me=server.getPlayerList().getPlayer(uuid);
                    var peer=server.getPlayerList().getPlayerByName(PEER);
                    var data=HatsSavedData.get(me.level());
                    check(data.getPlayer(uuid).equippedHat.enchanted && data.getPlayer(uuid).tokens==37,"Persisted equipment");
                    check(data.getPlayer(uuid).inventory.getFirst().count==3 && !data.getPlayer(peer.getUUID()).hasHat(TOP),"One hat moved");
                    server.getPlayerList().remove(peer);
                });
            }
            case 14 -> {
                if(!pending.isDone())return;
                pending.join();press(mc,"Home");
                check(labels(mc).contains("Gallery") && !labels(mc).contains("Stickers"),"One Gallery tile for photos and stickers");
                press(mc,"Gallery");press(mc,"Stickers");
            }
            case 15 -> {
                check(labels(mc).contains("Photos"),"Gallery photo tab");
                press(mc,"Photos");press(mc,"Home");
                check(labels(mc).contains("DuSocial") && labels(mc).contains("Settings"),"Updated launcher");
                mc.setScreen(null);
                physical(mc,GLFW.GLFW_KEY_0);
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            }
            case 16 -> {
                var handset=Class.forName("net.dusmp.phone.Handset");
                check((boolean)handset.getMethod("showing",net.minecraft.world.entity.LivingEntity.class).invoke(null,mc.player),"Equipped phone");
                var model=((net.minecraft.client.renderer.entity.player.PlayerRenderer)mc.getEntityRenderDispatcher().getRenderer(mc.player)).getModel();
                float age=mc.player.tickCount;
                model.setupAnim(mc.player,0,0,age,0,0);
                model.setupAnim(mc.player,0,0,age+6,0,0);
                check(model.head.xRot>.20f && model.rightArm.xRot<-.7f && model.hat.xRot==model.head.xRot,"Held phone head and arm pose");
                shot(mc,"handset-held");
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            }
            case 17 -> {
                shot(mc,"handset-first-person");
                finish(mc,"PASS upgraded Hats data, H, phone, trade, Gallery tabs, DuSocial, Settings and rendered 3D handset with a head-and-arms reading pose");
                return;
            }
            default -> throw new IllegalStateException("Unknown step "+phase);
        }
        next();
    }

    private void startTrade(Minecraft mc){
        var server=mc.getSingleplayerServer();
        UUID uuid=mc.player.getUUID();
        pending=server.submit(()->{
            var receiver=server.getPlayerList().getPlayer(uuid);
            var profile=new GameProfile(UUID.randomUUID(),PEER);
            var cookie=CommonListenerCookie.createInitial(profile,false);
            var sender=new ServerPlayer(server,receiver.serverLevel(),profile,cookie.clientInformation());
            var connection=new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            server.getPlayerList().placeNewPlayer(connection,sender,cookie);
            sender.moveTo(receiver.getX()+1,receiver.getY(),receiver.getZ());
            HatPart gift=HatRegistry.get(TOP).asHatPart(1);
            HatsSavedData.get(receiver.level()).addHatToInventory(sender.getUUID(),gift.copy());
            var offer=new TradeOffer(UUID.randomUUID(),sender.getUUID(),PEER,uuid,receiver.getGameProfile().getName(),
                    List.of(gift),List.of(),System.currentTimeMillis());
            check(TradeOfferStore.get().addOffer(offer)==TradeOfferStore.CreateResult.OK,"Test offer created");
            NetworkManager.sendToPlayer(receiver,HatsNetwork.INCOMING_TRADE_OFFER,PacketIncomingTradeOffer.encode(offer));
        });
    }
}
