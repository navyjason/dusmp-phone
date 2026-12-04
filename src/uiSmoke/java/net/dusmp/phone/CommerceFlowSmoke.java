package net.dusmp.phone;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Opt-in real-client journey; all fixtures live in a separate disposable world. */
final class CommerceFlowSmoke {
    private static int stage,delay;
    private static long started=System.nanoTime();
    private static final UUID SELLER=UUID.fromString("00000000-0000-0000-0000-000000000999");
    private static BlockPos display,shelf;
    private static long expected=19_100;
    private static String portrait;
    private static Exception portraitError;
    private static java.util.concurrent.CompletableFuture<?> languageReload;
    private static String label(String value){
        if(value.equals("Comprar Diamond"))return PhoneI18n.tr("dusmp_phone.buy_item",Items.DIAMOND.getDescription().getString());
        String key=switch(value){
            case "Tentar novamente"->"retry";case "Transferir"->"transfer";case "Continuar"->"continue";case "Confirmar envio"->"send_confirm";
            case "Ver extrato"->"statement_open";case "Copiar comprovante"->"receipt_copy";case "Início"->"home";case "Lojas"->"shops";
            case "Aumentar"->"increase";case "Pagar"->"pay";case "Extrato"->"statement";case "Perfil / ID"->"profile_id";
            case "Documento"->"id_flip_front";case "Dados"->"id_flip_back";case "Copiar registro"->"registration_copy";case "Fechar"->"close";
            default->null;
        };return key==null?value:PhoneI18n.tr("dusmp_phone."+key);
    }
    private static <T> List<T> widgets(Minecraft mc,Class<T> type){return mc.screen.children().stream().filter(type::isInstance).map(type::cast).toList();}
    private static boolean has(Minecraft mc,String label){return mc.screen!=null && widgets(mc,AbstractButton.class).stream().anyMatch(b->b.getMessage().getString().equals(label(label)));}
    private static void press(Minecraft mc,String label){
        var b=widgets(mc,AbstractButton.class).stream().filter(w->w.getMessage().getString().equals(label(label))).findFirst().orElseThrow();
        check(b.active,"Disabled "+label);b.onPress();
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void ready(boolean value){if(!value)throw new Pending();}
    private static final class Pending extends RuntimeException{}
    private static void shot(Minecraft mc,String name){Screenshot.grab(mc.gameDirectory,"paybro-commerce-"+name+".png",mc.getMainRenderTarget(),ignored->{});}
    private static Class<?> type(String name)throws Exception{return Class.forName(name);}
    private static Object call(Object object,String method,Class<?>[] signature,Object...args)throws Exception{return object.getClass().getMethod(method,signature).invoke(object,args);}
    private static Object bank(MinecraftServer server)throws Exception{return type("com.arthou.ducurrency.data.CurrencySavedData").getMethod("get",MinecraftServer.class).invoke(null,server);}
    private static long balance(MinecraftServer server,UUID player)throws Exception{return (long)call(bank(server),"getBalance",new Class[]{UUID.class},player);}
    private static Object transfer(MinecraftServer s,UUID from,UUID to,long cents,UUID id)throws Exception{
        return type("com.arthou.ducurrency.api.CurrencyBankApi").getMethod("transfer",MinecraftServer.class,UUID.class,UUID.class,long.class,String.class,String.class,UUID.class)
            .invoke(null,s,from,to,cents,"transfer","Teste integrado",id);
    }
    private static JsonObject buy(ServerPlayer p,BlockPos pos,int count,UUID id,long price)throws Exception{
        return (JsonObject)type("com.arthou.ducommerce.api.CommercePaybroApi").getMethod("buy",ServerPlayer.class,BlockPos.class,int.class,UUID.class,long.class).invoke(null,p,pos,count,id,price);
    }
    private static Object roundTrip(Object data,HolderLookup.Provider registry)throws Exception{
        var tag=(CompoundTag)call(data,"save",new Class[]{CompoundTag.class,HolderLookup.Provider.class},new CompoundTag(),registry);
        var load=data.getClass().getDeclaredMethod("load",CompoundTag.class,HolderLookup.Provider.class);load.setAccessible(true);return load.invoke(null,tag,registry);
    }
    private static Object shop(ServerPlayer p,BlockPos pos){return p.serverLevel().getBlockEntity(pos);}
    private static void setupShop(ServerPlayer buyer,ServerPlayer seller,BlockPos pos,String id,ItemStack item)throws Exception{
        var block=BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("ducommerce",id));
        check(block!=net.minecraft.world.level.block.Blocks.AIR,"Missing "+id);
        buyer.serverLevel().setBlockAndUpdate(pos.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        buyer.serverLevel().setBlockAndUpdate(pos,block.defaultBlockState());
        Object shop=shop(buyer,pos);check(shop!=null,"Missing shop entity");
        call(shop,"setOwner",new Class[]{ServerPlayer.class},seller);
        call(shop,"setSaleItem",new Class[]{ItemStack.class},item);
        call(shop,"setPriceCents",new Class[]{long.class},200L);
        call(shop,"depositFrom",new Class[]{ItemStack.class,int.class},item.copyWithCount(8),8);
        check((int)call(shop,"getAvailableStock",new Class[]{})==8,"Stock fixture");
    }
    private static void seed(MinecraftServer server,UUID buyerId)throws Exception{
        var p=server.getPlayerList().getPlayer(buyerId);var data=bank(server);
        call(data,"setBalance",new Class[]{UUID.class,long.class},buyerId,20_000L);
        call(data,"setBalance",new Class[]{UUID.class,long.class},SELLER,500L);
        var q=new JsonObject();q.addProperty("action","paybro_profile");
        q.addProperty("actor",SELLER.toString());
        var directoryQuery=PaybroBridge.prepare(q).body();
        check("directory".equals(directoryQuery.get("operation").getAsString()) && !directoryQuery.has("actor"),"Client chose its own wallet owner");
        var legacy=new CompoundTag();var entries=new ListTag();var row=new CompoundTag();row.putUUID("player",buyerId);row.putLong("cents",12300);entries.add(row);legacy.put("balances",entries);
        var load=data.getClass().getDeclaredMethod("load",CompoundTag.class,HolderLookup.Provider.class);load.setAccessible(true);
        check((long)call(load.invoke(null,legacy,server.registryAccess()),"getBalance",new Class[]{UUID.class},buyerId)==12300,"Legacy balances changed");
        UUID operation=UUID.randomUUID();
        check((boolean)call(transfer(server,buyerId,SELLER,500,operation),"success",new Class[]{}),"Transfer failed");
        check((boolean)call(transfer(server,buyerId,SELLER,500,operation),"success",new Class[]{}),"Retry failed");
        check(!(boolean)call(transfer(server,buyerId,SELLER,600,operation),"success",new Class[]{}),"Conflicting retry accepted");
        check(!(boolean)call(transfer(server,buyerId,SELLER,0,UUID.randomUUID()),"success",new Class[]{}),"Zero transfer accepted");
        check(balance(server,buyerId)==19500 && balance(server,SELLER)==1000,"Duplicate bank charge");
        var seller=new ServerPlayer(server,p.serverLevel(),new GameProfile(SELLER,"ShopKeeper"),ClientInformation.createDefault());
        display=p.blockPosition().offset(2,0,0);shelf=p.blockPosition().offset(3,0,0);
        setupShop(p,seller,display,"sale_display",new ItemStack(Items.DIAMOND));
        setupShop(p,seller,shelf,"sale_shelf",new ItemStack(Items.EMERALD));
        UUID purchase=UUID.randomUUID();
        check(buy(p,display,2,purchase,200).has("success"),"Purchase failed");
        check(buy(p,display,2,purchase,200).has("success"),"Purchase retry failed");
        check(buy(p,display,1,purchase,200).has("error"),"Conflicting purchase accepted");
        check(buy(p,display,1,UUID.randomUUID(),100).has("error"),"Changed price accepted");
        check(buy(p,display,64,UUID.randomUUID(),200).has("error"),"Stock overdraw accepted");
        check(balance(server,buyerId)==expected && balance(server,SELLER)==1400,"Purchase debit incorrect");
        check(p.getInventory().countItem(Items.DIAMOND)==2 && (int)call(shop(p,display),"getAvailableStock",new Class[]{})==6,"Duplicate delivery");
        var savedInventory=p.getInventory().items.stream().map(ItemStack::copy).toList();
        try{
            for(int i=0;i<p.getInventory().items.size();i++)p.getInventory().items.set(i,new ItemStack(Items.COBBLESTONE,64));
            check(buy(p,display,1,UUID.randomUUID(),200).get("error").getAsString().equals("inventory_full"),"Full inventory was charged");
        }finally{for(int i=0;i<savedInventory.size();i++)p.getInventory().items.set(i,savedInventory.get(i));}
        call(data,"setBalance",new Class[]{UUID.class,long.class},buyerId,0L);
        check(buy(p,display,1,UUID.randomUUID(),200).get("error").getAsString().equals("insufficient_balance"),"Empty account purchase accepted");
        call(data,"setBalance",new Class[]{UUID.class,long.class},buyerId,expected);
        check(balance(server,SELLER)==1400 && (int)call(shop(p,display),"getAvailableStock",new Class[]{})==6,"Rejected purchase changed stock or seller balance");
        check((long)call(roundTrip(data,server.registryAccess()),"getBalance",new Class[]{UUID.class},buyerId)==expected,"Bank persistence");
        Object purchases=type("com.arthou.ducommerce.server.CommercePurchaseData").getMethod("get",MinecraftServer.class).invoke(null,server);
        check(call(roundTrip(purchases,server.registryAccess()),"get",new Class[]{UUID.class},purchase)!=null,"Purchase receipt persistence");
    }
    static void tick(Minecraft mc){
        if(stage<0 || delay-->0)return;
        try{
            switch(stage){
                case 0->{ready(mc.screen instanceof PhoneScreen && mc.player!=null);var id=mc.player.getUUID();mc.getSingleplayerServer().submit(()->{try{seed(mc.getSingleplayerServer(),id);}catch(Exception e){throw new RuntimeException(e);}}).join();press(mc,"Paybro");}
                case 1->{ready(has(mc,"Tentar novamente"));check(!has(mc,"Transferir"),"Payments enabled without wallet data");PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"unavailable");press(mc,"Tentar novamente");}
                case 2->{ready(has(mc,"Transferir"));PhoneUiSmoke.verifyPaybroLayout(mc);PhoneUiSmoke.verifyPaybroAccount(mc);shot(mc,"home");press(mc,"Transferir");}
                case 3->{var fields=widgets(mc,EditBox.class);fields.get(0).setValue("Lojista");fields.get(1).setValue("5");press(mc,"Continuar");}
                case 4->{ready(has(mc,"Confirmar envio"));PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"transfer-review");press(mc,"Confirmar envio");press(mc,"Confirmar envio");}
                case 5->{ready(has(mc,"Copiar comprovante"));PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"receipt");expected-=500;verifyBalance(mc);press(mc,"Copiar comprovante");check(mc.keyboardHandler.getClipboard().contains(PhoneI18n.money(500)) && mc.keyboardHandler.getClipboard().contains("Lojista"),"Receipt missing amount or Discord name");press(mc,"Extrato");}
                case 6->{ready(widgets(mc,AbstractButton.class).stream().anyMatch(b->b.getClass().getSimpleName().equals("TransactionRow")));shot(mc,"statement");check(!has(mc,"Lojas"),"Shops still available in Paybro");widgets(mc,AbstractButton.class).stream().filter(b->b.getClass().getSimpleName().equals("TransactionRow")).findFirst().orElseThrow().onPress();}
                case 7->{ready(has(mc,"Copiar comprovante"));press(mc,PhoneI18n.tr("gui.back"));}
                case 8->{ready(widgets(mc,AbstractButton.class).stream().anyMatch(b->b.getClass().getSimpleName().equals("TransactionRow")));press(mc,"Início");}
                case 9->{ready(has(mc,"Transferir"));press(mc,"Extrato");}
                case 10->{PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"purchases-statement");mc.options.guiScale().set(4);mc.resizeDisplay();}
                case 11->{PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"statement-scale4");press(mc,PhoneI18n.tr("dusmp_phone.profile"));}
                case 12->{PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"profile-scale4");press(mc,PhoneI18n.tr("gui.back"));press(mc,PhoneI18n.tr("gui.back"));}
                case 13->{ready(mc.screen instanceof PhoneScreen);press(mc,"Paybro");}
                case 14->{ready(has(mc,"Transferir"));PhoneUiSmoke.verifyPaybroAccount(mc);}
                case 15->{ready(has(mc,"Transferir"));PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"home-scale4");mc.options.guiScale().set(3);mc.resizeDisplay();mc.setScreen(null);openShop(mc,false);}
                case 16->{ready(mc.screen!=null && mc.screen.getClass().getSimpleName().equals("VendingBoxScreen"));var nativeOwner=mc.screen.getClass().getDeclaredField("ownerName");nativeOwner.setAccessible(true);ready("Lojista".equals(nativeOwner.get(mc.screen)));shot(mc,"native-shop");String label=has(mc,"Buy")?"Buy":"Comprar";press(mc,label);check(!widgets(mc,AbstractButton.class).stream().filter(b->b.getMessage().getString().equals(label)).findFirst().orElseThrow().active,"Native buy remained clickable");}
                case 17->{ready(mc.player.getInventory().countItem(Items.DIAMOND)==3);expected-=200;verifyBalance(mc);mc.setScreen(null);openShop(mc,true);delay=12;}
                case 18->{ready(mc.screen!=null && mc.screen.getClass().getSimpleName().equals("VendingBoxScreen"));shot(mc,"native-owner");mc.setScreen(null);var id=mc.player.getUUID();mc.getSingleplayerServer().submit(()->{var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);for(int xx=-1;xx<3;xx++)for(int zz=-4;zz<2;zz++){var at=display.offset(xx,-1,zz);p.serverLevel().setBlockAndUpdate(at,net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState());for(int yy=1;yy<=3;yy++){var clear=at.above(yy);if(!clear.equals(display) && !clear.equals(shelf))p.serverLevel().setBlockAndUpdate(clear,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());}}p.teleportTo(display.getX()+1,display.getY(),display.getZ()-3.5);p.connection.teleport(display.getX()+1,display.getY(),display.getZ()-3.5,0,12);}).join();mc.options.hideGui=true;}
                case 19->{shot(mc,"blocks");mc.options.hideGui=false;Object profile=type("com.arthou.ducard.data.Profile").getConstructor().newInstance();profile.getClass().getField("stage").set(profile,9);profile.getClass().getField("spoken").set(profile,"pt_br");var constructor=type("com.arthou.ducard.client.SetupScreen").getDeclaredConstructor(profile.getClass());constructor.setAccessible(true);mc.setScreen((net.minecraft.client.gui.screens.Screen)constructor.newInstance(profile));}
                case 20->{var method=type("com.arthou.ducard.client.PhotoCapture").getDeclaredMethod("take",type("com.arthou.ducard.client.CanvasScreen"),int.class,int.class,int.class,int.class,java.util.function.Consumer.class,java.util.function.Consumer.class);method.setAccessible(true);method.invoke(null,mc.screen,112,167,168,204,(java.util.function.Consumer<String>)s->portrait=s,(java.util.function.Consumer<Exception>)e->portraitError=e);}
                case 21->{if(portraitError!=null)throw portraitError;ready(portrait!=null);var id=mc.player.getUUID();mc.getSingleplayerServer().submit(()->{try{seedDocument(mc.getSingleplayerServer(),id);}catch(Exception e){throw new RuntimeException(e);}}).join();Handset.open("Home");press(mc,"ID");}
                case 22->{ready(documentReady(mc));PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"digital-id");press(mc,"Dados");}
                case 23->{PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"digital-id-data");var flip=widgets(mc,AbstractButton.class).stream().filter(b->b.getMessage().getString().equals(label("Documento"))).findFirst().orElseThrow();mc.screen.mouseScrolled(flip.getX()+3,flip.getY()+3,0,-40);}
                case 24->{shot(mc,"digital-id-scroll");press(mc,"Copiar registro");check(mc.keyboardHandler.getClipboard().equals(mc.player.getStringUUID()),"Wrong document ID");mc.options.guiScale().set(4);mc.resizeDisplay();press(mc,"Documento");}
                case 25->{PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"digital-id-scale4");press(mc,"Back");press(mc,"Paybro");}
                case 26->{ready(has(mc,"Transferir"));PhoneUiSmoke.verifyPaybroAccount(mc);mc.getLanguageManager().setSelected("pt_br");mc.options.languageCode="pt_br";languageReload=mc.reloadResourcePacks();}
                case 27->{ready(languageReload.isDone());check(PhoneI18n.tr("dusmp_phone.digital_wallet").equals("Carteira digital"),"Game language did not reach document");IdentityScreen.open(mc.screen);}
                case 28->{ready(documentReady(mc));PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"id-portugues");press(mc,"Dados");}
                case 29->{shot(mc,"id-dados-portugues");PaybroScreen.open(mc.screen);}
                case 30->{ready(has(mc,"Transferir"));PhoneUiSmoke.verifyPaybroAccount(mc);}
                case 31->{ready(has(mc,"Transferir"));PhoneUiSmoke.verifyPaybroLayout(mc);shot(mc,"home-portugues");}
                case 32->{Files.writeString(mc.gameDirectory.toPath().resolve("commerce-check.txt"),"PASS: wallet opens for the connected player, recovers from a directory outage and reopens directly; legacy bank balances; ledger persistence; transfer/retry/conflict/zero validation; two functional sale blocks; purchase/retry/stock/price/inventory-full/insufficient-balance checks; durable purchase receipts; Paybro balance, transfer, clipboard receipt, scrollable activity and receipt navigation; GUI scales 3 and 4; native buyer purchase and owner screen; DuCard actual captured portrait, public field mask, double-sided card scrolling, copy registration and compact layout; live Minecraft language reload English to Portuguese for Paybro and ID. Final balance "+expected+" cents.");stage=-1;mc.stop();return;}
            }
            stage++;delay=12;started=System.nanoTime();
        }catch(Pending pending){if(System.nanoTime()-started>90_000_000_000L)fail(mc,new AssertionError("Timed out at "+stage));}
        catch(Throwable error){fail(mc,error);}
    }
    private static void verifyBalance(Minecraft mc){var id=mc.player.getUUID();long actual=mc.getSingleplayerServer().submit(()->{try{return balance(mc.getSingleplayerServer(),id);}catch(Exception e){throw new RuntimeException(e);}}).join();check(actual==expected,"Balance "+actual+" expected "+expected);}
    private static boolean documentReady(Minecraft mc)throws Exception{if(!(mc.screen instanceof IdentityScreen))return false;var f=IdentityScreen.class.getDeclaredField("fields");f.setAccessible(true);var fields=(JsonObject)f.get(mc.screen);if(fields.isEmpty()){if(has(mc,"Tentar novamente"))press(mc,"Tentar novamente");return false;}check(fields.get("name").getAsString().equals("Alex Vale"),"Wrong DuCard name");check(fields.get("photo").getAsString().equals(portrait),"Wrong DuCard portrait");check(!fields.has("biography"),"Private biography leaked onto a card");var photo=IdentityScreen.class.getDeclaredField("photo");photo.setAccessible(true);check(photo.get(mc.screen)!=null,"DuCard portrait did not load");return true;}
    @SuppressWarnings("unchecked") private static void seedDocument(MinecraftServer server,UUID id)throws Exception{
        var field=type("com.arthou.ducard.server.SetupServer").getDeclaredField("store");field.setAccessible(true);Object store=field.get(null);Object profile=call(store,"get",new Class[]{UUID.class},id);var cls=profile.getClass();var fields=(java.util.Map<String,String>)cls.getField("fields").get(profile);
        fields.put("name","Alex Vale");fields.put("age","24");fields.put("nationality","BR");fields.put("gender","male");fields.put("pronouns","Ele/dele");fields.put("nickname","Alex");fields.put("photo",portrait);fields.put("biography","Explorador e comerciante. ".repeat(32));fields.put("history","Chegou à cidade para abrir uma loja de equipamentos.");cls.getField("complete").set(profile,true);cls.getField("stage").set(profile,12);call(profile,"publish",new Class[]{});call(store,"save",new Class[]{cls},profile);
        var own=IdentityBridge.document(server.getPlayerList().getPlayer(id));check(own.getAsJsonObject("profile").getAsJsonObject("fields").has("biography"),"Private self document unavailable");
        var other=new ServerPlayer(server,server.overworld(),new GameProfile(SELLER,"ShopKeeper"),ClientInformation.createDefault());check(!IdentityBridge.document(other).get("complete").getAsBoolean(),"Another player's card leaked");
    }
    private static void openShop(Minecraft mc,boolean owner){var id=mc.player.getUUID();mc.getSingleplayerServer().submit(()->{try{var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);Object shop=shop(p,display);if(owner)call(shop,"setOwner",new Class[]{ServerPlayer.class},p);type("com.arthou.ducommerce.network.CommerceNetwork").getMethod("openVendingBox",ServerPlayer.class,BlockPos.class,shop.getClass(),boolean.class).invoke(null,p,display,shop,owner);}catch(Exception e){throw new RuntimeException(e);}}).join();}
    private static void fail(Minecraft mc,Throwable error){error.printStackTrace();try{Files.writeString(mc.gameDirectory.toPath().resolve("commerce-check.txt"),"FAIL stage "+stage+": "+error);}catch(Exception ignored){}shot(mc,"failure");stage=-1;mc.stop();}
}
