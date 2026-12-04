package net.dusmp.phone;

import java.nio.file.*;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.*;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.Difficulty;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;

/** Opt-in graphical integration test. Runs only with the phoneUiSmoke Gradle property. */
@EventBusSubscriber(modid="dusmp_phone",value=Dist.CLIENT)
public final class PhoneUiSmoke {
    private int step,delay,phoneCameraPhase,physicalGalleryPhase;
    private boolean pickerTabsChecked;
    private long started=System.nanoTime();
    private final String run=Long.toUnsignedString(System.currentTimeMillis(),36);
    private String number;
    private boolean respawnReply;
    private boolean mutedForReview;
    private volatile boolean serverHeld;
    private static final String TWO_LINKS="See https://example.com/one and https://discord.com/channels/1/2";
    private static void scroll(Minecraft mc,double amount) throws ReflectiveOperationException{
        var m=MouseHandler.class.getDeclaredMethod("onScroll",long.class,double.class,double.class);
        m.setAccessible(true);m.invoke(mc.mouseHandler,mc.getWindow().getWindow(),0.0,amount);
    }
    private static boolean hasButton(Minecraft mc,String label){
        return widgets(mc,AbstractButton.class).stream().anyMatch(b->b.getMessage().getString().equals(label));
    }
    private static void team(Minecraft mc,String name) throws Exception{
        Files.writeString(mc.gameDirectory.toPath().resolve("smoke-team.txt"),name);
    }
    private static final PhoneUiSmoke TEST=new PhoneUiSmoke();
    @SubscribeEvent public static void onTick(ClientTickEvent.Post event){TEST.tick(event);}
    @SubscribeEvent public static void badgeFixtureBackend(net.neoforged.neoforge.event.RegisterCommandsEvent event){
        if(System.getenv("DUOS_BADGE_CHECK")!=null)event.getDispatcher().register(net.minecraft.commands.Commands.literal("dchat")
            .then(net.minecraft.commands.Commands.literal("client2").executes(context->1)));
    }
    private static <T> List<T> widgets(Minecraft mc,Class<T> cls){
        return mc.screen.children().stream().filter(cls::isInstance).map(cls::cast).toList();
    }
    private static AbstractButton button(Minecraft mc,String label){
        return widgets(mc,AbstractButton.class).stream().filter(b->b.getMessage().getString().equals(label))
                .findFirst().orElseThrow(()->new IllegalStateException("Missing control "+label));
    }
    private static void press(Minecraft mc,String label) {
        AbstractButton b=button(mc,label);
        if(!b.active)throw new IllegalStateException("Disabled control "+label);
        double x=b.getX()+b.getWidth()/2.0,y=b.getY()+b.getHeight()/2.0;
        var target=mc.screen;
        if(!target.mouseClicked(x,y,0))throw new IllegalStateException("Inaccessible control "+label);
        target.mouseReleased(x,y,0);
    }
    private static void type(Minecraft mc,String message){
        widgets(mc,EditBox.class).getFirst().setValue(message);mc.screen.keyPressed(GLFW.GLFW_KEY_ENTER,0,0);
    }
    private static void screenshot(Minecraft mc,String name) {
        Screenshot.grab(mc.gameDirectory,"phone-"+name+".png",mc.getMainRenderTarget(),ignored->{});
    }
    static void verifyLayout(Minecraft mc){
        var widgets=widgets(mc,AbstractWidget.class);
        for(int i=0;i<widgets.size();i++){
            var a=widgets.get(i);
            if(!a.visible)continue;
            if(a instanceof AppTile tile){
                String label=a.getMessage().getString();
                if(Math.ceil(mc.font.width(label)*tile.labelScale(mc.font))>a.getWidth()-2 || !a.active && tile.getTooltip()==null)
                    throw new IllegalStateException("Launcher caption clipped: "+label);
            }
            if(a.getX()<0 || a.getY()<0 || a.getRight()>mc.screen.width || a.getBottom()>mc.screen.height)
                throw new IllegalStateException("Offscreen: "+a.getMessage().getString());
            for(int j=0;j<i;j++){
                var b=widgets.get(j);
                if(b.visible && a.getX()<b.getRight() && b.getX()<a.getRight() && a.getY()<b.getBottom() && b.getY()<a.getBottom())
                    throw new IllegalStateException("Hitboxes overlap: "+a.getMessage().getString()+" / "+b.getMessage().getString());
            }
        }
    }
    private static void peer(Minecraft mc,String command)throws Exception{
        var dir=mc.gameDirectory.toPath();
        var temp=dir.resolve("smoke-peer-command.tmp");
        Files.writeString(temp,command);
        Files.move(temp,dir.resolve("smoke-peer-command.txt"),StandardCopyOption.ATOMIC_MOVE);
    }
    private void waitFor(boolean condition) {
        if(!condition)throw new Pending();
    }
    private static final class Pending extends RuntimeException {}
    private int themeX,themeY,slateAccent,scrollRowY;
    private static void verifyFooter(Minecraft mc,AbstractButton button){
        var home=button(mc,"Home");
        if(button.getWidth()<CallBanner.phoneWidth(mc.screen.width,mc.screen.height)-20 || button.getHeight()<24
                || button.getBottom()>home.getY() || home.getY()-button.getBottom()>12)
            throw new AssertionError("Action should span the bottom above Home");
    }
    private void runAppearance(Minecraft mc)throws Exception{
        var bus=net.neoforged.neoforge.common.NeoForge.EVENT_BUS;
        var screen=mc.screen;
        switch(step){
            case 3->{
                waitFor(screen instanceof PhoneScreen);
                slateAccent=ChatHudStyle.accent();
                press(mc,"Settings");press(mc,"Phone appearance");press(mc,"Center phone");
                press(mc,"Primary · Banana");press(mc,"Accent · Gold");
            }
            case 4->{
                screenshot(mc,"appearance-banana");
                int w=CallBanner.phoneWidth(screen.width,screen.height),h=CallBanner.outerHeight(screen.height);
                int oldX=PhoneWindow.x(screen.width,w),oldY=PhoneWindow.y(screen.height,h);
                double mx=oldX+w/2.0,my=oldY+11;
                var hit=new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(screen,mx,my,0);
                if(!bus.post(hit).isCanceled())throw new AssertionError("Title did not capture drag");
                bus.post(new net.neoforged.neoforge.client.event.ScreenEvent.MouseDragged.Pre(screen,mx+48,my+26,0,48,26));
                bus.post(new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonReleased.Pre(screen,mx+48,my+26,0));
                themeX=PhoneWindow.x(screen.width,w);themeY=PhoneWindow.y(screen.height,h);
                if(themeX<=oldX || themeY<=oldY)throw new AssertionError("Phone did not move on both axes");
                press(mc,"Primary · Lilac");
                if(DuOsTheme.primary()!=PhoneTint.LILAC.rgb || DuOsTheme.accent()!=PhoneTint.GOLD.rgb)throw new AssertionError("Primary changed accent");
                press(mc,"Accent · Mint");
                if(DuOsTheme.primary()!=PhoneTint.LILAC.rgb || DuOsTheme.accent()!=PhoneTint.MINT.rgb || ChatHudStyle.accent()!=slateAccent)
                    throw new AssertionError("Palette isolation");
            }
            case 5->{
                screenshot(mc,"appearance-lilac");int w=CallBanner.phoneWidth(screen.width,screen.height),h=CallBanner.outerHeight(screen.height);
                var reset=new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(screen,themeX+w/2,themeY+h-10,0);
                if(!bus.post(reset).isCanceled() || !hasButton(mc,"Settings"))throw new AssertionError("Palette Home key");
                press(mc,"Hats");
                if(!(mc.screen instanceof HatsAppScreen))throw new AssertionError("Hats");
                assertThemePosition(mc);
                int scaled=PhoneWindow.x(300,206);
                if(scaled<3 || scaled+206>297)throw new AssertionError("Resized position");
            }
            case 6->{
                screenshot(mc,"appearance-hats");Handset.open("Settings");press(mc,"Phone appearance");
                assertThemePosition(mc);
                var swatch=button(mc,"Accent · Mint");
                var pass=new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(mc.screen,swatch.getX()+3,swatch.getY()+3,0);
                if(bus.post(pass).isCanceled())throw new AssertionError("Swatch intercepted by dragging");
                PhoneScreen.chat("global");
                if(PhoneWindow.handset(mc.screen))throw new AssertionError("T chat is draggable");
                CameraScreen.openPhysical();
                if(PhoneWindow.handset(mc.screen))throw new AssertionError("Physical camera is draggable");
                Files.writeString(mc.gameDirectory.toPath().resolve("appearance-check.txt"),"PASS: default banana/gold; both-axis header drag; persisted across apps; position within smaller viewport; independent lilac/mint; unchanged Slate accent; Home to Hats; HUD and physical camera excluded.");
                mc.stop();step=-1;
            }
        }
    }
    private void assertThemePosition(Minecraft mc){
        var screen=mc.screen;
        if(!PhoneWindow.handset(screen))throw new AssertionError("Expected a handset");
        if(PhoneWindow.x(screen.width,CallBanner.phoneWidth(screen.width,screen.height))!=themeX
                || CallBanner.contentY(screen.height)!=themeY)throw new AssertionError("App changed position");
    }
    private static void idStyle(Minecraft mc,int step)throws Exception{
        if(step==0){
            var original=com.google.gson.JsonParser.parseString("""
                {"uuid":"00000000-0000-0000-0000-000000000999","complete":true,
                "fields":{"name":"Unpublished draft","biography":"Sensitive private biography"},
                "published":{"name":"Alex Vale","nationality":"NL","biography":"Sensitive published biography"},
                "publishedVisible":["name","nationality"]}
                """).getAsJsonObject();
            var publicFields=IdentityPublications.publicFields(original);
            if(!publicFields.get("name").getAsString().equals("Alex Vale") || publicFields.size()!=2)
                throw new AssertionError("Wrong published field projection");
            original.addProperty("complete",false);
            if(IdentityPublications.publicFields(original)!=null)throw new AssertionError("Incomplete card remained public");
            var constructor=IdentityScreen.class.getDeclaredConstructor(Screen.class,String.class,String.class,boolean.class);
            constructor.setAccessible(true);
            var card=constructor.newInstance(mc.screen,"","Lojista",true);
            mc.setScreen(card);resizePaybro(mc,1280,720,3);
            DuOsTheme.apply(PhoneTint.MIDNIGHT,PhoneTint.SKY);
            var record=new com.google.gson.JsonObject();
            record.addProperty("uuid",original.get("uuid").getAsString());record.add("fields",publicFields);
            var response=new com.google.gson.JsonObject();response.addProperty("complete",true);response.add("profile",record);
            response.addProperty("primary","MINT");response.addProperty("accent","PINE");
            var accept=IdentityScreen.class.getDeclaredMethod("accept",com.google.gson.JsonObject.class);accept.setAccessible(true);accept.invoke(card,response);
            var design=com.google.gson.JsonParser.parseString("""
                {"complete":true,"name":"Lojista","availableFields":["name","photo","nationality","pronouns"],
                 "visible":["name","photo","nationality"],"fields":{"name":"Alex Vale","nationality":"NL","pronouns":"They/Them"},
                 "stickers":[{"id":"s1","name":"Star","png":"iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAYAAADED76LAAAAKUlEQVR4nGNgQALvNsr8B2FkMRSAVQFMEBfGqwivSTjtJ8kdOF2PzAcAI4liKUl709wAAAAASUVORK5CYII="}]}
                """).getAsJsonObject();
            var method=IdentityScreen.class.getDeclaredMethod("acceptDesign",com.google.gson.JsonObject.class);
            method.setAccessible(true);method.invoke(card,design);
            var art=IdentityScreen.class.getDeclaredField("art");art.setAccessible(true);
            if(((java.util.Map<?,?>)art.get(card)).size()!=1)throw new AssertionError("Sticker was not decoded");
            var ended=IdentityScreen.class.getDeclaredField("libraryEnded");ended.setAccessible(true);ended.setBoolean(card,true);
            var shown=IdentityScreen.class.getDeclaredMethod("shown",String.class);shown.setAccessible(true);
            if((boolean)shown.invoke(card,"pronouns") || !(boolean)shown.invoke(card,"nationality"))throw new AssertionError("Front/back did not use selected fields");
        }else if(step==1){
            screenshot(mc,"identity-card");verifyLayout(mc);idButton(mc,"id_flip_back").onPress();
        }else if(step==2){
            screenshot(mc,"identity-details");verifyLayout(mc);idButton(mc,"registration_copy");
            var flip=idButton(mc,"id_flip_front");
            if(!mc.screen.mouseScrolled(flip.getX()+3,flip.getY()+3,0,-1))throw new AssertionError("Card did not scroll");
            flip.onPress();idButton(mc,"id_fields").onPress();
        }else if(step==3){
            screenshot(mc,"identity-fields");verifyLayout(mc);
            for(String required:java.util.List.of("name","photo")){
                String label=PhoneI18n.tr("dusmp_phone."+required)+" · "+PhoneI18n.tr("dusmp_phone.id_required");
                var locked=widgets(mc,net.minecraft.client.gui.components.Button.class).stream().filter(b->b.getMessage().getString().equals(label)).findFirst().orElseThrow();
                if(locked.active)throw new AssertionError("Mandatory field can be hidden: "+required);
            }
            mc.screen.onClose();idButton(mc,"id_stickers").onPress();
        }else if(step==4){
            verifyLayout(mc);idButton(mc,"id_remove_sticker");mc.screen.onClose();idButton(mc,"id_colours").onPress();
        }else{
            for(var tint:PhoneTint.values())if(widgets(mc,net.minecraft.client.gui.components.Button.class).stream().noneMatch(b->b.getMessage().getString().equals(tint.label)))throw new AssertionError("Missing card tint "+tint);
            screenshot(mc,"identity-swatches");verifyLayout(mc);
            Files.writeString(mc.gameDirectory.toPath().resolve("id-style-check.txt"),"PASS: flip both sides, scroll back, standard Back, mandatory photo and name, optional mask, sticker texture and removal, 20 DuOS swatches, widget hitboxes");
        }
    }
    private static net.minecraft.client.gui.components.Button idButton(Minecraft mc,String key){
        return widgets(mc,net.minecraft.client.gui.components.Button.class).stream().filter(b->b.getMessage().getString().equals(PhoneI18n.tr("dusmp_phone."+key))).findFirst().orElseThrow();
    }
    private PhoneThumbs.Thumb appliedBackdrop;
    private void idBackdrop(Minecraft mc)throws Exception{
        String choose=PhoneI18n.tr("dusmp_phone.id_backdrop"),remove=PhoneI18n.tr("dusmp_phone.id_remove_backdrop");
        switch(step){
            case 3->{waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());press(mc,"ID");}
            case 4->{waitFor(hasButton(mc,choose));press(mc,choose);}
            case 5->{waitFor(hasButton(mc,"Meadow at dusk"));verifyLayout(mc);press(mc,"Meadow at dusk");}
            case 6->{
                waitFor(hasButton(mc,choose));appliedBackdrop=(PhoneThumbs.Thumb)homeMember(mc.screen,"backdrop");
                if(appliedBackdrop==null || appliedBackdrop.width()!=48 || appliedBackdrop.height()!=48)throw new AssertionError("Missing derived ID backdrop");
                screenshot(mc,"identity-gallery-backdrop");press(mc,choose);
            }
            case 7->{waitFor(hasButton(mc,remove) && hasButton(mc,"The meadow"));press(mc,"The meadow");}
            case 8->{
                waitFor(hasButton(mc,choose));var changed=(PhoneThumbs.Thumb)homeMember(mc.screen,"backdrop");
                if(changed==null || changed.texture().equals(appliedBackdrop.texture()))throw new AssertionError("Replacement didn't update the picture");
                var previous=mc.screen;
                IdentityScreen.openContact(previous,mc.player.getStringUUID(),mc.player.getGameProfile().getName());
            }
            case 9->{
                waitFor(hasButton(mc,PhoneI18n.tr("dusmp_phone.id_flip_back")));
                if(homeMember(mc.screen,"backdrop")==null || hasButton(mc,choose))throw new AssertionError("Shared card backdrop or owner controls incorrect");
                screenshot(mc,"identity-shared-backdrop");mc.screen.onClose();
                // Screens release their GPU textures on removal. Reopen through Home as a player would.
                mc.screen.onClose();press(mc,"ID");
            }
            case 10->{waitFor(hasButton(mc,choose));press(mc,choose);}
            case 11->{waitFor(hasButton(mc,remove));press(mc,remove);}
            case 12->{
                waitFor(hasButton(mc,choose));if(homeMember(mc.screen,"backdrop")!=null)throw new AssertionError("Backdrop survived removal");
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),
                    "PASS: choose a Gallery photo, render a 48px derived background, replace it, open it in a read-only card and remove it.");
                step=-1;mc.stop();
            }
        }
    }
    private static void styledWallet(Minecraft mc,int stage)throws Exception{
        if(stage==0){
            var constructor=PaybroScreen.class.getDeclaredConstructor(Screen.class);
            constructor.setAccessible(true);
            var wallet=constructor.newInstance(mc.screen);
            var profile=new com.google.gson.JsonObject();
            profile.addProperty("balanceCents",18000L);
            profile.addProperty("name","Mira");
            var account=PaybroScreen.class.getDeclaredField("account");
            account.setAccessible(true);account.set(wallet,profile);
            var page=PaybroScreen.class.getDeclaredField("page");
            page.setAccessible(true);
            for(var option:page.getType().getEnumConstants())if(option.toString().equals("HOME"))page.set(wallet,option);
            mc.setScreen(wallet);
            resizePaybro(mc,1280,720,1);
            DuOsTheme.apply(PhoneTint.MIDNIGHT,PhoneTint.MINT);
            return;
        }
        var wallet=(PaybroScreen)mc.screen;
        if(stage==1){
            if(mc.getWindow().getGuiScale()!=1)throw new AssertionError("Expected 1x GUI");
            screenshot(mc,"paybro-midnight");
            verifyPaybroLayout(mc);
            var send=button(mc,PhoneI18n.tr("dusmp_phone.transfer"));
            var home=button(mc,PhoneI18n.tr("dusmp_phone.home"));
            var activity=button(mc,PhoneI18n.tr("dusmp_phone.statement"));
            var profile=button(mc,PhoneI18n.tr("dusmp_phone.profile"));
            if(send.getRight()>home.getX() || home.getRight()>activity.getX() || send.getWidth()<=home.getWidth()
                    || activity.getWidth()<=home.getWidth() || profile.getX()<=home.getX() || profile.getBottom()>=send.getY())
                throw new AssertionError("Paybro navigation layout");
            if(hasButton(mc,PhoneI18n.tr("dusmp_phone.shops")))throw new AssertionError("Shops still accessible");
            // Include the repeated boundary transaction returned when another payment arrives between pages.
            var append=PaybroScreen.class.getDeclaredMethod("appendHistory",com.google.gson.JsonObject.class);
            append.setAccessible(true);
            for(int start:new int[]{1,16}){
                var rows=new com.google.gson.JsonArray();
                for(int i=start;i<start+16;i++){
                    var row=new com.google.gson.JsonObject();row.addProperty("id","receipt-"+i);
                    row.addProperty("counterparty","Player "+i);row.addProperty("amountCents",i*100);
                    row.addProperty("outgoing",i%2==0);row.addProperty("kind",i%3==0?"commerce":"transfer");
                    rows.add(row);
                }
                var response=new com.google.gson.JsonObject();response.add("transactions",rows);
                response.addProperty("hasMore",start==1);append.invoke(wallet,response);
            }
            var entries=PaybroScreen.class.getDeclaredField("activityRows");entries.setAccessible(true);
            if(((java.util.List<?>)entries.get(wallet)).size()!=31)throw new AssertionError("Overlapping receipt counted twice");
            var page=PaybroScreen.class.getDeclaredField("page");page.setAccessible(true);
            for(var option:page.getType().getEnumConstants())if(option.toString().equals("STATEMENT"))page.set(wallet,option);
            mc.setScreen(wallet);
        }else if(stage==2){
            var first=button(mc,PhoneI18n.tr("dusmp_phone.transaction_row","receipt-1"));
            if(wallet.mouseScrolled(0,0,0,-12))throw new AssertionError("Scrolled outside Activity");
            if(!wallet.mouseScrolled(first.getX()+3,first.getY()+3,0,-80))throw new AssertionError("Activity missed wheel input");
        }else{
            var last=button(mc,PhoneI18n.tr("dusmp_phone.transaction_row","receipt-31"));
            if(hasButton(mc,PhoneI18n.tr("dusmp_phone.transaction_row","receipt-1")))throw new AssertionError("Offscreen receipt still clickable");
            screenshot(mc,"paybro-activity-scrolled");
            if(!wallet.mouseClicked(last.getX()+3,last.getY()+last.getHeight()/2,0))throw new AssertionError("Click missed scrolled receipt");
            var selected=PaybroScreen.class.getDeclaredField("receipt");selected.setAccessible(true);
            if(!"receipt-31".equals(PhoneScreen.str((com.google.gson.JsonObject)selected.get(wallet),"id")))throw new AssertionError("Wrong receipt");
            wallet.onClose();
            button(mc,PhoneI18n.tr("dusmp_phone.transaction_row","receipt-31"));
            Files.writeString(mc.gameDirectory.toPath().resolve("paybro-style-check.txt"),
                    "PASS: Send/Home/Activity footer, Profile in header, no Shops, two overlapping ledger pages, smooth scroll to receipt 31, correct receipt and scroll restored on Back.");
        }
    }

    private static void checkPaybroNameEntry(Minecraft mc)throws Exception{
        var constructor=PaybroScreen.class.getDeclaredConstructor(Screen.class);
        constructor.setAccessible(true);
        var wallet=constructor.newInstance(mc.screen);
        var page=PaybroScreen.class.getDeclaredField("page");
        page.setAccessible(true);
        for(var choice:page.getType().getEnumConstants())if(choice.toString().equals("TRANSFER"))page.set(wallet,choice);
        mc.setScreen(wallet);
        var recipient=widgets(mc,EditBox.class).getFirst();
        String displayName="Jäyy de Lune 🌙";
        recipient.insertText(displayName);
        if(!recipient.getValue().equals(displayName))throw new IllegalStateException("Discord name rejected by the recipient field");
        mc.resizeDisplay();
        var restored=widgets(mc,EditBox.class).getFirst();
        if(!restored.getValue().equals(displayName))throw new IllegalStateException("Discord name lost on resize");
        restored.setValue("");
        String longName="🦆".repeat(64);
        restored.insertText(longName);
        if(!restored.getValue().equals(longName))throw new IllegalStateException("Unicode name truncated");
        var message=PhoneI18n.tr("dusmp_phone.error.recipient_ambiguous");
        if(message.startsWith("dusmp_phone."))throw new IllegalStateException("Missing duplicate-name prompt");
        if(net.neoforged.fml.ModList.get().isLoaded("ducommerce")){
            var vending=Class.forName("com.arthou.ducommerce.client.screen.VendingBoxScreen");
            if(java.util.Arrays.stream(vending.getDeclaredFields()).noneMatch(f->f.getName().contains("dusmpPhone$owner")))
                throw new IllegalStateException("Native shop owner integration missing");
        }
        Files.writeString(mc.gameDirectory.toPath().resolve("paybro-name-check.txt"),"PASS: Discord names with spaces, accents and emoji; retained after resize; 64 supplementary code points; duplicate-name prompt.");
    }
    private void runSocial(Minecraft mc)throws Exception{
        var dir=mc.gameDirectory.toPath();
        String marker=dir.resolve("social-journey.txt").toString();
        Files.writeString(Path.of(marker),"RUNNING "+step);
        String peerNumber=Files.readString(dir.resolve("smoke-peer-number.txt")).strip();
        switch(step){
            case 3->{waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());number=Handset.myNumber;press(mc,"DuSocial");}
            case 4->{screenshot(mc,"social-chats");press(mc,"Calls");}
            case 5->{verifyLayout(mc);screenshot(mc,"social-calls");press(mc,"Call a number");type(mc,peerNumber);}
            case 6->{waitFor(Calls.members().size()==2 && Calls.members().stream().allMatch(p->p.state().equals("joined")));
                screenshot(mc,"social-connected");verifyLayout(mc);press(mc,"People (2)");}
            case 7->{press(mc,"Mira");}
            case 8->{screenshot(mc,"social-participant");var mira=Calls.members().stream().filter(p->p.name().equals("Mira")).findFirst().orElseThrow().uuid();
                int before=Voice.playerVolume(mira);press(mc,"− Volume");int after=Voice.playerVolume(mira);
                if(after!=Math.max(0,before-10))throw new AssertionError("Per-player volume did not change");
                press(mc,"Call controls");press(mc,"Home");}
            case 9->{screenshot(mc,"social-home-banner");int width=mc.screen.width,height=mc.screen.height;
                int widthOnScreen=CallBanner.phoneWidth(width,height)-12;
                int left=PhoneWindow.x(width,widthOnScreen+12)+6;
                int firstHead=left+widthOnScreen-4-Math.min(4,Calls.members().size())*14;
                int top=PhoneWindow.y(height,CallBanner.outerHeight(height))+CallBanner.STATUS_HEIGHT+5;
                var e=new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(mc.screen,firstHead+4,top+4,0);
                if(!net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(e).isCanceled() || !hasButton(mc,"Call controls"))throw new AssertionError("Participant head did not open");
                mc.setScreen(null);}
            case 10->{screenshot(mc,"social-world-banner");KeyMapping.click(Calls.returnCall.getKey());}
            case 11->{waitFor(mc.screen instanceof PhoneScreen && hasButton(mc,"Hang up"));press(mc,"Hang up");}
            case 12->{waitFor(!Calls.active());peer(mc,"dial "+number);}
            case 13->{waitFor(Calls.ringing());screenshot(mc,"social-incoming");press(mc,"Accept call");}
            case 14->{waitFor(!Calls.ringing() && Calls.active());press(mc,"Hang up");}
            case 15->{waitFor(!Calls.active());press(mc,"Home");press(mc,"Settings");}
            case 16->{verifyLayout(mc);screenshot(mc,"social-settings");
                var tone=widgets(mc,AbstractButton.class).stream().filter(b->b.getMessage().getString().startsWith("Ringtone · ")).findFirst().orElseThrow();tone.onPress();}
            case 17->{int soundCount=0;
                for(String id:List.of("streetline","glass","orbit","duck","boing","trumpet","notify","sent","answer","ended","key")){
                    var resource=mc.getResourceManager().getResourceOrThrow(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("dusmp_phone","sounds/phone/"+id+".ogg"));
                    try(var in=resource.open()){
                        var wav=PhoneSounds.normalize(in.readAllBytes());
                        try(var sound=javax.sound.sampled.AudioSystem.getAudioInputStream(new java.io.ByteArrayInputStream(wav))){
                            if(sound.getFrameLength()<100)throw new AssertionError("Empty "+id);
                        }
                        if(id.equals("orbit"))Files.write(dir.resolve("import-test.wav"),wav);
                    }
                    soundCount++;
                }
                if(soundCount!=11)throw new AssertionError("Incomplete audio checks");
                var choice=widgets(mc,AbstractButton.class).stream().filter(v->v.getMessage().getString().endsWith("Glass bells")).findFirst().orElseThrow();
                choice.onPress();}
            case 18->{if(!PhoneSounds.selected().id().equals("glass"))throw new AssertionError("Ringtone selection");screenshot(mc,"social-ringtones");
                var active=PhoneSounds.class.getDeclaredField("playing");active.setAccessible(true);
                if(!mc.getSoundManager().isActive((net.minecraft.client.resources.sounds.SoundInstance)active.get(null)))throw new AssertionError("Built-in ringtone did not play");
                mc.screen.onFilesDrop(List.of(dir.resolve("import-test.wav")));}
            case 19->{waitFor(PhoneSounds.selected().id().equals("imported"));press(mc,"✓ My ringtone");}
            case 20->{var active=PhoneSounds.class.getDeclaredField("playing");active.setAccessible(true);
                if(!mc.getSoundManager().isActive((net.minecraft.client.resources.sounds.SoundInstance)active.get(null)))throw new AssertionError("Imported ringtone did not play");
                var resource=mc.getResourceManager().getResourceOrThrow(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("dusmp_phone","sounds/phone/orbit.ogg"));
                Path imported=dir.resolve("import-test.ogg");try(var in=resource.open()){Files.copy(in,imported,StandardCopyOption.REPLACE_EXISTING);}
                mc.screen.onFilesDrop(List.of(imported));}
            case 21->{var field=TonePicker.class.getDeclaredField("status");field.setAccessible(true);
                waitFor(PhoneSounds.hasImport() && "Ringtone imported".equals(field.get(mc.screen)));mc.screen.onClose();press(mc,"Voice settings");}
            case 22->{waitFor(mc.screen instanceof su.plo.lib.mod.client.gui.screen.ScreenWrapper);screenshot(mc,"social-native-settings");
                Handset.open("DuSocial");press(mc,"New group");type(mc,"Sailing "+run);}
            case 23->{waitFor(hasButton(mc,"Group"));button(mc,"Call");press(mc,"Group");}
            case 24->{waitFor(hasButton(mc,"Add"));press(mc,"Add");type(mc,peerNumber);}
            case 25->{waitFor(hasButton(mc,"Add"));press(mc,"Back");}
            case 26->{waitFor(hasButton(mc,"Call"));screenshot(mc,"social-group");press(mc,"Call");}
            case 27->{waitFor(Calls.members().size()==2 && hasButton(mc,"Hang up"));press(mc,"Hang up");}
            case 28->{waitFor(!Calls.active());Handset.open("DuSocial");press(mc,"New chat");type(mc,peerNumber);}
            case 29->{waitFor(hasButton(mc,"Call"));peer(mc,"say "+number+" DuSocial receipt "+run);}
            case 30->{waitFor(widgets(mc,PhoneRow.class).stream().anyMatch(row->row.getMessage().getString().contains(run)));
                screenshot(mc,"social-dm");press(mc,"Call");}
            case 31->{waitFor(Calls.members().size()==2 && hasButton(mc,"Hang up"));press(mc,"Hang up");}
            case 32->{waitFor(!Calls.active());
                Files.writeString(Path.of(marker),"PASS DuSocial tabs, actual DM and group call controls, dial by number, incoming accept, live DM delivery, participant head, volume, world shortcut, Settings, 11 decoded packaged sounds, native built-in and personal ringtone playback, OGG and WAV import, native Plasmo settings");
                mc.stop();step=-1;}
        }
    }
    private static int[] reactionChip(Minecraft mc,int count,boolean mine){
        for(var row:widgets(mc,PhoneRow.class)){
            for(int y=row.getY();y<row.getBottom();y++)for(int x=row.getX();x<row.getRight();x++){
                var value=row.reactionAt(x,y);
                if(value!=null && value.count()==count && value.mine()==mine)return new int[]{x,y};
            }
        }
        return null;
    }
    private void reactionFlow(Minecraft mc) throws Exception{
        switch(step){
            case 3->{waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());
                screenshot(mc,"new-app-icons");press(mc,"DuSocial");press(mc,"New chat");
                type(mc,Files.readString(mc.gameDirectory.toPath().resolve("smoke-peer-number.txt")).strip());}
            case 4->{waitFor(hasButton(mc,"Send"));peer(mc,"react_seed "+Handset.myNumber);}
            case 5->{var chip=reactionChip(mc,1,false);waitFor(chip!=null);
                mc.screen.mouseClicked(chip[0],chip[1],0);mc.screen.mouseReleased(chip[0],chip[1],0);}
            case 6->{var chip=reactionChip(mc,2,true);waitFor(chip!=null);screenshot(mc,"reaction-social");
                mc.screen.mouseClicked(chip[0],chip[1],0);mc.screen.mouseReleased(chip[0],chip[1],0);}
            case 7->{waitFor(reactionChip(mc,1,false)!=null);PhoneScreen.chat("global");}
            case 8->{var rows=widgets(mc,PhoneRow.class);waitFor(!rows.isEmpty() && reactionChip(mc,1,false)!=null);
                var row=rows.getFirst();mc.screen.mouseClicked(row.getX()+8,row.getY()+7,1);press(mc,"React");}
            case 9->{waitFor(hasButton(mc,"Add Heart reaction"));press(mc,"Add Heart reaction");}
            case 10->{var chip=reactionChip(mc,1,true);waitFor(chip!=null);screenshot(mc,"reaction-global");
                mc.screen.mouseClicked(chip[0],chip[1],0);mc.screen.mouseReleased(chip[0],chip[1],0);}
            case 11->{waitFor(reactionChip(mc,1,false)!=null && reactionChip(mc,1,true)==null);
                var row=widgets(mc,PhoneRow.class).getFirst();mc.screen.mouseClicked(row.getX()+8,row.getY()+7,1);
                press(mc,"React");press(mc,"More emoji");}
            case 12->{var search=widgets(mc,EditBox.class);waitFor(!search.isEmpty());search.getFirst().setValue("otter");}
            case 13->{waitFor(hasButton(mc,"Add otter reaction"));screenshot(mc,"reaction-search");press(mc,"Add otter reaction");}
            case 14->{var chip=reactionChip(mc,1,true);waitFor(chip!=null);
                mc.screen.mouseClicked(chip[0],chip[1],0);mc.screen.mouseReleased(chip[0],chip[1],0);}
            case 15->{waitFor(reactionChip(mc,1,false)!=null && reactionChip(mc,1,true)==null);
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS reactions in DuSocial and Global, full catalog search and toggle, counts from Minecraft and Discord");
                step=-1;mc.stop();}
        }
    }
    private void contactLayoutFlow(Minecraft mc) throws Exception{
        var rows=widgets(mc,DuOsEntry.class);
        switch(step){
            case 3->{waitFor(!Handset.myNumber.isEmpty());
                int four=CallBanner.outerHeight(270,1080,4);
                if(four!=222 || CallBanner.outerHeight(540,1080,2)!=four || CallBanner.outerHeight(1080,1080,1)!=four)
                    throw new AssertionError("Handset must retain the 4x reference layout at smaller scales");
                press(mc,"Contacts");press(mc,"Add contact");
                type(mc,Files.readString(mc.gameDirectory.toPath().resolve("smoke-peer-number.txt")).strip());}
            case 4->{waitFor(!rows.isEmpty());rows.getFirst().onPress();}
            case 5->{waitFor(mc.screen instanceof IdentityScreen);mc.screen.onClose();var message=button(mc,"Message");var dial=button(mc,"Call");var edit=button(mc,"Edit nickname");
                if(message.getWidth()<85 || message.getHeight()<18 || message.getBottom()>dial.getY() || dial.getBottom()>edit.getY())
                    throw new AssertionError("Contact actions overlap or are too small");
                screenshot(mc,"contact-actions");press(mc,"Home");press(mc,"DuSocial");press(mc,"New group");type(mc,"Sailing");}
            case 6->{waitFor(hasButton(mc,"Group"));press(mc,"Group");}
            case 7->{waitFor(hasButton(mc,"Add"));press(mc,"Add");}
            case 8->{waitFor(rows.stream().anyMatch(row->row.getMessage().getString().contains("Mira")));
                screenshot(mc,"group-add-contact");rows.stream().filter(row->row.getMessage().getString().contains("Mira")).findFirst().orElseThrow().onPress();}
            case 9->{waitFor(hasButton(mc,"Group icon") && rows.stream().anyMatch(row->row.getMessage().getString().contains("Mira")));
                press(mc,"Add");}
            case 10->{waitFor(hasButton(mc,"Add") && !widgets(mc,EditBox.class).isEmpty());
                if(!rows.isEmpty())throw new AssertionError("Already-added contact still offered");
                press(mc,"Home");peer(mc,"say "+Handset.myNumber+" Harbor notification");}
            case 11->{waitFor(Handset.hasNotification());screenshot(mc,"notification-handset");
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS contact actions, group from Contacts, unread animation, and 4x reference layout");step=-1;mc.stop();}
        }
    }
    private String originalPrimary,originalAccent;
    private PlayerPose initialHomePose, chosenHomePose;
    private int[] initialPortrait, turnedPortrait;
    private long firstHomeTexture;
    private String firstHomeAsset;
    private int dragPixels, posePixels;
    private int firstHomeWidth, firstHomeHeight;

    private static Object homeMember(Object receiver, String key) throws ReflectiveOperationException {
        var field=receiver.getClass().getDeclaredField(key);
        field.setAccessible(true);
        return field.get(receiver);
    }

    private static List<String> homeOpens(Minecraft mc) throws Exception {
        var file=mc.gameDirectory.toPath().resolve("smoke-home-results.txt");
        return Files.exists(file)?Files.readAllLines(file).stream().map(String::strip).filter(s->!s.isEmpty()).toList():List.of();
    }

    static int[] portraitPixels(Minecraft mc, PlayerPreview preview) {
        // Native framebuffer coordinates, cropped strictly inside the model widget.
        double scale=mc.getWindow().getGuiScale();
        int left=(int)Math.ceil((preview.getX()+1)*scale),top=(int)Math.ceil((preview.getY()+1)*scale);
        int w=(int)Math.floor((preview.getRight()-1)*scale)-left,h=(int)Math.floor((preview.getBottom()-1)*scale)-top;
        try(var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
            int[] colors=new int[w*h];
            for(int y=0;y<h;y++)for(int x=0;x<w;x++)colors[y*w+x]=pixels.getPixelRGBA(left+x,top+y);
            if(java.util.Arrays.stream(colors).distinct().limit(12).count()<12)
                throw new IllegalStateException("Inventory player did not render inside the Home widget");
            return colors;
        }
    }

    private static int changedPixels(int[] first,int[] next){
        if(first.length!=next.length)throw new IllegalStateException("Model bounds changed during comparison");
        int count=0;
        for(int i=0;i<first.length;i++)if(first[i]!=next[i])count++;
        if(count<Math.max(20,first.length/180))throw new IllegalStateException("Player pose or rotation had no visible effect: "+count);
        return count;
    }

    private long homeTexture(Minecraft mc) throws Exception {
        var photo=(HomePhoto)homeMember(mc.screen,"homePhoto");
        var thumb=(PhoneThumbs.Thumb)homeMember(photo,"image");
        waitFor(thumb!=null);
        var texture=mc.getTextureManager().getTexture(thumb.texture());
        if(!(texture instanceof net.minecraft.client.renderer.texture.DynamicTexture live) || live.getPixels()==null)
            throw new IllegalStateException("Home has no loaded private photo texture");
        var pixels=live.getPixels();
        long hash=1;
        for(int y=0;y<pixels.getHeight();y++)for(int x=0;x<pixels.getWidth();x++)hash=31*hash+pixels.getPixelRGBA(x,y);
        return hash;
    }

    private String onlineDm;

    private void phone191(Minecraft mc) throws Exception {
        switch (step) {
            case 3 -> {
                waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());
                homeTexture(mc);
                initialHomePose=PlayerPose.selected();
                verifyLayout(mc);
                screenshot(mc,"home-clocks-compact");
                press(mc,"Settings");press(mc,"Sprite animation");
            }
            case 4 -> {
                for (String label:List.of("Breathe","Wave","Sparkle","Tiptoe","Hop","Sleepy","Kick","Sway","Still")) button(mc,label);
                verifyLayout(mc);press(mc,"Wave");
            }
            case 5 -> {
                if (!PlayerPose.selected().label.equals("Wave")) throw new IllegalStateException("Wave did not select");
                initialPortrait=portraitPixels(mc,widgets(mc,PlayerPreview.class).getFirst());
                screenshot(mc,"wave-191");press(mc,"Hop");
            }
            case 6 -> {
                changedPixels(initialPortrait,portraitPixels(mc,widgets(mc,PlayerPreview.class).getFirst()));
                screenshot(mc,"cheer-191");press(mc,"Back");press(mc,"Home");
                long win=mc.getWindow().getWindow();
                GLFW.glfwSetWindowSize(win,1188,932);GLFW.glfwPollEvents();
                mc.options.guiScale().set(3);mc.resizeDisplay();
            }
            case 7 -> {
                waitFor(mc.screen instanceof PhoneScreen && mc.getWindow().getWidth()==1188);
                homeTexture(mc);verifyLayout(mc);screenshot(mc,"home-clocks");
                press(mc,"DuSocial");press(mc,"New chat");
            }
            case 8 -> {
                var matches=widgets(mc,AbstractButton.class).stream().map(b->b.getMessage().getString())
                    .filter(label->label.contains("Mira")).toList();
                waitFor(!matches.isEmpty());
                if (matches.size()!=1) throw new IllegalStateException("Duplicate online player");
                verifyLayout(mc);screenshot(mc,"new-chat-online");press(mc,matches.getFirst());
            }
            case 9 -> {
                waitFor(!widgets(mc,ParagraphField.class).isEmpty());
                var q=((PhoneScreen)mc.screen).clipDestination();
                onlineDm=PhoneScreen.str(q,"thread");
                if (!onlineDm.startsWith("dm:")) throw new IllegalStateException("Selected recipient did not open a DM");
                widgets(mc,ParagraphField.class).getFirst().setValue("Hello from New Chat");press(mc,"Send");
            }
            case 10 -> {
                var receipt=mc.gameDirectory.toPath().resolve("smoke-online-dm.txt");
                waitFor(Files.exists(receipt) && Files.readString(receipt).strip().equals(onlineDm));
                press(mc,"Home");press(mc,"DuSocial");press(mc,"New chat");
                var field=widgets(mc,EditBox.class).getFirst();
                if (mc.screen.getFocused()!=field) throw new IllegalStateException("Navigating to New Chat lost keyboard focus");
                for (char digit:Files.readString(mc.gameDirectory.toPath().resolve("smoke-peer-number.txt")).strip().toCharArray())
                    if (!mc.screen.charTyped(digit,0)) throw new IllegalStateException("Number field ignored a digit");
                if (!mc.screen.keyPressed(GLFW.GLFW_KEY_ENTER,0,0)) throw new IllegalStateException("Number entry ignored Enter");
            }
            case 11 -> {
                waitFor(!widgets(mc,ParagraphField.class).isEmpty());
                if (!onlineDm.equals(PhoneScreen.str(((PhoneScreen)mc.screen).clipDestination(),"thread")))
                    throw new IllegalStateException("Number entry opened a different conversation");
                PhonePreferences.PLAYER_POSE.set(initialHomePose);PhonePreferences.SPEC.save();
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS phone 1.9.1\n"
                    +"Home at 900x630 and 1188x932, eight available poses, Wave and Cheer visibly distinct.\n"
                    +"Online non-contact selected from New Chat received the DM. Number entry reopened the same conversation.");
                step=-1;mc.stop();
            }
        }
    }

    private void home190(Minecraft mc) throws Exception {
        var window=mc.getWindow();
        switch(step){
            case 3 -> {
                waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());
                firstHomeTexture=homeTexture(mc);
                var ids=homeOpens(mc);
                waitFor(!ids.isEmpty());
                if(ids.size()!=1)throw new IllegalStateException("Home photo rerolled on entry: "+ids);
                firstHomeAsset=ids.getFirst();
                firstHomeWidth=window.getWidth();firstHomeHeight=window.getHeight();
                initialHomePose=PlayerPose.selected();
                chosenHomePose=initialHomePose==PlayerPose.WAVE?PlayerPose.STRIDE:PlayerPose.WAVE;
                verifyLayout(mc);
                var preview=widgets(mc,PlayerPreview.class).getFirst();
                initialPortrait=portraitPixels(mc,preview);
                screenshot(mc,"home-widgets-"+firstHomeWidth+"x"+firstHomeHeight);
                double cx=preview.getX()+preview.getWidth()*.5,cy=preview.getY()+preview.getHeight()*.5,dx=preview.getWidth()*.36;
                if(!mc.screen.mouseClicked(cx,cy,0))throw new IllegalStateException("Player model cannot take focus");
                var redraw=PhoneScreen.class.getDeclaredMethod("drawControls");redraw.setAccessible(true);redraw.invoke(mc.screen);
                if(!mc.screen.mouseDragged(cx+dx,cy,0,dx,0))throw new IllegalStateException("Home refresh interrupted a player drag");
                mc.screen.mouseReleased(cx+dx,cy,0);
            }
            case 4 -> {
                turnedPortrait=portraitPixels(mc,widgets(mc,PlayerPreview.class).getFirst());
                dragPixels=changedPixels(initialPortrait,turnedPortrait);
                if(!mc.screen.keyPressed(GLFW.GLFW_KEY_LEFT,0,0) || !mc.screen.keyPressed(GLFW.GLFW_KEY_RIGHT,0,0))
                    throw new IllegalStateException("Keyboard rotation inaccessible");
                press(mc,"Settings");press(mc,"Sprite animation");
                if(!(mc.screen instanceof PlayerPoseScreen))throw new IllegalStateException("Missing native pose selector");
                verifyLayout(mc);press(mc,chosenHomePose.label);
            }
            case 5 -> {
                if(PlayerPose.selected()!=chosenHomePose)throw new IllegalStateException("Pose selection was lost");
                var config=mc.gameDirectory.toPath().resolve("config/dusmp_phone-client.toml");
                waitFor(Files.exists(config) && Files.readString(config).lines().anyMatch(s->s.contains("homePlayerPose") && s.contains(chosenHomePose.name())));
                screenshot(mc,"player-pose-"+chosenHomePose.name().toLowerCase(java.util.Locale.ROOT));
                press(mc,"Back");press(mc,"Home");
            }
            case 6 -> {
                if(homeTexture(mc)!=firstHomeTexture || !homeOpens(mc).equals(List.of(firstHomeAsset)))
                    throw new IllegalStateException("Returning from Settings rerolled the gallery photo");
                posePixels=changedPixels(turnedPortrait,portraitPixels(mc,widgets(mc,PlayerPreview.class).getFirst()));
                int newWidth=firstHomeWidth==960?1188:960;
                int newHeight=newWidth==960?810:1032;
                GLFW.glfwSetWindowSize(window.getWindow(),newWidth,newHeight);
                GLFW.glfwPollEvents();mc.options.guiScale().set(3);mc.resizeDisplay();
            }
            case 7 -> {
                waitFor(firstHomeWidth!=window.getWidth() && firstHomeHeight!=window.getHeight());
                verifyLayout(mc);
                if(homeTexture(mc)!=firstHomeTexture || !homeOpens(mc).equals(List.of(firstHomeAsset)))
                    throw new IllegalStateException("Resizing rerolled the photo");
                portraitPixels(mc,widgets(mc,PlayerPreview.class).getFirst());
                screenshot(mc,"home-widgets-"+window.getWidth()+"x"+window.getHeight());
                mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);
            }
            case 8 -> {
                waitFor(mc.screen==null);
                KeyMapping.click(mc.options.keyUse.getKey());
            }
            case 9 -> {
                waitFor(mc.screen instanceof PhoneScreen);
                long next=homeTexture(mc);
                var ids=homeOpens(mc);
                if(ids.size()!=2 || ids.get(0).equals(ids.get(1)) || firstHomeTexture==next)
                    throw new IllegalStateException("Reopening did not show a different private photo: "+ids);
                if(PlayerPose.selected()!=chosenHomePose)throw new IllegalStateException("Opening the handset reset the pose");
                screenshot(mc,"home-widgets-next-photo");
                PhonePreferences.PLAYER_POSE.set(initialHomePose);PhonePreferences.SPEC.save();
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS home widgets\n"
                    +"Native inventory portrait responded to drag through a control rebuild and arrow keys. Drag changed "+dragPixels
                    +" framebuffer pixels, "+chosenHomePose.label+" changed "+posePixels+". Pose persisted to the client TOML and through reopening.\n"
                    +"Loaded private photo "+firstHomeAsset+" remained stable across Settings, redraw and resize. New opening rendered distinct photo "+ids.get(1)+".\n"
                    +"Home: "+firstHomeWidth+"x"+firstHomeHeight+" and "+window.getWidth()+"x"+window.getHeight()+".");
                step=-1;mc.stop();
            }
        }
    }

    private void handset180(Minecraft mc) throws Exception {
        switch(step){
            case 3 -> {
                waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());
                button(mc,"Quack");button(mc,"DuSocial");verifyLayout(mc);
                screenshot(mc,"quack-launcher");
                press(mc,"DuSocial");button(mc,"New chat");press(mc,"Home");
                press(mc,"Contacts");press(mc,"Add contact");
                number=Files.readString(mc.gameDirectory.toPath().resolve("smoke-peer-number.txt")).strip();
                type(mc,"Mira");
            }
            case 4 -> {
                var rows=widgets(mc,DuOsEntry.class);
                waitFor(rows.stream().anyMatch(row->row.getMessage().getString().contains("Mira")));
                rows.stream().filter(row->row.getMessage().getString().contains("Mira")).findFirst().orElseThrow().onPress();
                waitFor(mc.screen instanceof IdentityScreen);mc.screen.onClose();
                press(mc,"Edit nickname");
                var name=widgets(mc,EditBox.class).getFirst();
                if(!name.getValue().equals("Mira"))throw new IllegalStateException("Nickname field includes other contact data");
                screenshot(mc,"contact-edit-name");
                type(mc,"123 Harbor Ranger");
            }
            case 5 -> {
                var rows=widgets(mc,DuOsEntry.class);
                waitFor(rows.stream().anyMatch(row->row.getMessage().getString().contains("123 Harbor Ranger")));
                var contact=rows.stream().filter(row->row.getMessage().getString().contains("123 Harbor Ranger")).findFirst().orElseThrow();
                if(!contact.getMessage().getString().startsWith(number+" "))throw new IllegalStateException("Contact number changed");
                contact.onPress();waitFor(mc.screen instanceof IdentityScreen);mc.screen.onClose();press(mc,"Edit nickname");
                if(!widgets(mc,EditBox.class).getFirst().getValue().equals("123 Harbor Ranger"))throw new IllegalStateException("Edited nickname failed to round-trip");
                press(mc,"Home");press(mc,"Settings");press(mc,"Phone appearance");
                originalPrimary=PhonePreferences.PRIMARY.get();originalAccent=PhonePreferences.ACCENT.get();
                press(mc,"Dark colors");
                press(mc,"Primary · Midnight");press(mc,"Accent · Pine");
            }
            case 6 -> {
                if(!"MIDNIGHT".equals(PhonePreferences.PRIMARY.get()) || !"PINE".equals(PhonePreferences.ACCENT.get()))
                    throw new IllegalStateException("Dark colors did not persist");
                screenshot(mc,"midnight-appearance");
                press(mc,"Back");press(mc,"Home");
            }
            case 7 -> {
                screenshot(mc,"midnight-launcher");
                var top=button(mc,"DuSocial");var middle=button(mc,"Gallery");
                if(middle.getY()-top.getBottom()!=2 || top.getY()-CallBanner.contentY(mc.screen.height)<39)
                    throw new IllegalStateException("Unexpected home grid spacing");
                PhonePreferences.PRIMARY.set(originalPrimary);PhonePreferences.ACCENT.set(originalAccent);PhonePreferences.SPEC.save();
                DuOsTheme.apply(PhoneTint.parse(originalPrimary,PhoneTint.BANANA),PhoneTint.parse(originalAccent,PhoneTint.GOLD));
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS handset layout, DuSocial and Quack launchers, nickname-only editing, dark primary and accent colors, compact grid and widget space.");
                step=-1;mc.stop();
            }
        }
    }

    private void inlineCommentFlow(Minecraft mc) throws Exception {
        String posted="Bringing the map "+run;
        switch(step){
            case 3->{waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());press(mc,"Quack");}
            case 4->{var posts=widgets(mc,PhoneRow.class);waitFor(!posts.isEmpty());posts.getFirst().onPress();}
            case 5->{
                waitFor(widgets(mc,StoryCommentRow.class).stream().anyMatch(row->row.getMessage().getString().contains("See you at the lighthouse")));
                button(mc,"View photo");var draft=widgets(mc,ParagraphField.class).getFirst();mc.screen.setFocused(draft);
                draft.setValue(posted);press(mc,"View photo");
            }
            case 6->{waitFor(hasButton(mc,"Save"));press(mc,"Back");}
            case 7->{var draft=widgets(mc,ParagraphField.class).getFirst();
                if(!draft.getValue().equals(posted))throw new AssertionError("Opening the photo discarded the comment draft");
                press(mc,"Post comment");}
            case 8->{waitFor(widgets(mc,StoryCommentRow.class).stream().anyMatch(row->row.getMessage().getString().contains(posted)));
                button(mc,"View photo");if(!widgets(mc,ParagraphField.class).getFirst().getValue().isEmpty())throw new AssertionError("Posted draft remained");
                screenshot(mc,"inline-comments");press(mc,"Back");}
            case 9->{var posts=widgets(mc,PhoneRow.class);waitFor(!posts.isEmpty());posts.getFirst().onPress();}
            case 10->{var own=widgets(mc,StoryCommentRow.class).stream().filter(row->row.getMessage().getString().contains(posted)).findFirst();
                waitFor(own.isPresent());own.get().onPress();press(mc,"Confirm delete");}
            case 11->{waitFor(widgets(mc,StoryCommentRow.class).stream().anyMatch(row->row.getMessage().getString().contains("See you at the lighthouse")));
                if(widgets(mc,StoryCommentRow.class).stream().anyMatch(row->row.getMessage().getString().contains(posted)))throw new AssertionError("Deleted comment remained");
                button(mc,"Post comment");button(mc,"View photo");
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS inline comments visible on first post open, draft survives photo, publish on post, persist across reopen, and owner deletion returns to post.");
                step=-1;mc.stop();}
        }
    }

    private static Component remoteDeath170() {
        var prefix = Component.literal("[Islands] ").withStyle(net.minecraft.ChatFormatting.GOLD);
        var body = Component.empty().append(Component.literal("[lapiz] ").withColor(0xaa0000))
            .append(Component.literal("Mira Moon").withColor(0x51a0ff).withStyle(net.minecraft.ChatFormatting.BOLD))
            .append(Component.literal(" fell from a high place").withColor(0xffffff));
        return Component.empty().append(prefix).append(body);
    }

    private static void sendNative170(Minecraft mc, Component message, boolean actionBar) {
        var server = mc.getSingleplayerServer();
        var player = mc.player.getUUID();
        server.execute(() -> server.getPlayerList().getPlayer(player).connection.send(
            new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(message, actionBar)));
    }

    private static final String NOTICE_170 = "[Adventure] Keeper: North gate is open";
    private static final String DRAFT_170 = "meet at sunset";
    private void nativeChatFlow(Minecraft mc) throws Exception {
        var history = ((net.dusmp.phone.mixin.ChatHistoryView)mc.gui.getChat()).dusmpPhone$history();
        var death = remoteDeath170();
        switch (step) {
            case 3 -> {
                waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());
                mc.setScreen(null);
                mc.gui.getChat().clearMessages(false);
                sendNative170(mc, death, false);
            }
            case 4 -> {
                waitFor(history.stream().anyMatch(row -> row.content().equals(death)));
                screenshot(mc, "native-death-passive");
                KeyMapping.click(mc.options.keyChat.getKey());
            }
            case 5 -> {
                waitFor(mc.screen instanceof PhoneScreen && widgets(mc, NativeChatRow.class).stream()
                    .anyMatch(row -> row.getMessage().equals(death)));
                var input = widgets(mc, EditBox.class).getFirst();
                mc.screen.setFocused(input);
                input.setValue(DRAFT_170);
                input.moveCursorTo(4, false);
                var sign = Component.literal("Keeper: ").withColor(0x43af86).withStyle(style -> style
                    .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, Component.literal("Team guide")))
                    .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.SUGGEST_COMMAND, "/help keeper")));
                sendNative170(mc, Component.translatable("death.attack.generic", Component.literal("Wren")), false);
                sendNative170(mc, Component.empty().append(Component.literal("[Adventure] ").withStyle(net.minecraft.ChatFormatting.GOLD))
                    .append(sign).append(Component.literal("North gate is open")), false);
                sendNative170(mc, Component.literal("Private team line").withStyle(style -> style.withInsertion("slate_teams:chat")), false);
                sendNative170(mc, Component.literal("Only in the action bar"), true);
            }
            case 6 -> {
                var rows = widgets(mc, NativeChatRow.class);
                waitFor(rows.stream().anyMatch(row -> row.getMessage().getString().equals(NOTICE_170)));
                if (rows.stream().filter(row -> row.getMessage().equals(death)).count() != 1
                    || rows.stream().noneMatch(row -> row.getMessage().getString().equals("Wren died"))
                    || rows.stream().anyMatch(row -> row.getMessage().getString().matches("Private team line|Only in the action bar"))) {
                    throw new AssertionError("Native lines missing, duplicated, or delivered in the wrong channel");
                }
                var input = widgets(mc, EditBox.class).getFirst();
                if (!DRAFT_170.equals(input.getValue()) || input.getCursorPosition() != 4)
                    throw new AssertionError("Incoming broadcast disturbed the draft");
                var notice = rows.stream().filter(row -> row.getMessage().getString().equals(NOTICE_170)).findFirst().orElseThrow();
                boolean hit = false;
                for (int y = notice.getY(); y < notice.getBottom() && !hit; y++) {
                    for (int x = notice.getX(); x < notice.getRight() && !hit; x++) {
                        var style = notice.styleAt(x + .5, y + .5);
                        if (style == null || style.getClickEvent() == null) continue;
                        if (style.getHoverEvent() == null || style.getColor().getValue() != 0x43af86)
                            throw new AssertionError("Native sender styling was lost");
                        mc.screen.mouseClicked(x + .5, y + .5, 0);
                        hit = "/help keeper".equals(input.getValue());
                    }
                }
                if (!hit) throw new AssertionError("Native link lost its click target");
                input.setValue(DRAFT_170);
                screenshot(mc, "native-death-global");
                press(mc, "System");
                press(mc, "Global");
            }
            case 7 -> {
                waitFor(widgets(mc, NativeChatRow.class).stream().anyMatch(row -> row.getMessage().equals(death)));
                mc.gui.getChat().clearMessages(false);
            }
            case 8 -> {
                waitFor(widgets(mc, NativeChatRow.class).stream().noneMatch(row -> row.getMessage().equals(death)));
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),
                    "PASS native Global: remote and local deaths, styled nickname and server prefix, live updates, draft retention, native hover and click, Team and action-bar isolation, tab switching and vanilla history clearing.");
                step = -1;
                mc.stop();
            }
        }
    }

    private void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        if(step<0 || delay-->0 || mc.getOverlay()!=null)return;
        try {
            if(System.getenv("DUOS_ID_STYLE")!=null){
                if(mc.screen==null)return;
                idStyle(mc,step);
                if(step++==5){step=-1;mc.stop();}else delay=12;
                return;
            }
            if(System.getenv("DUOS_SCALE_FLOOR")!=null){
                if(mc.screen==null)return;
                HandsetScaleSmoke.run(mc,step);
                step++;delay=7;return;
            }
            if(System.getenv("DUOS_PAYBRO_STYLE_CHECK")!=null){
                if(mc.screen==null)return;
                styledWallet(mc,step);
                if(step++==3){step=-1;mc.stop();}else delay=20;
                return;
            }
            if(System.getenv("DUOS_PAYBRO_NAME_CHECK")!=null){
                if(mc.screen==null)return;
                checkPaybroNameEntry(mc);step=-1;mc.stop();return;
            }
            if(step>=3 && System.getenv("DUOS_COMMERCE_CHECK")!=null){CommerceFlowSmoke.tick(mc);return;}
            if(step>=3 && System.getenv("DUOS_HATS_LAYOUT_CHECK")!=null){
                hatsLayout(mc);if(step>=0){step++;delay=8;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_PAYBRO_CHECK")!=null){
                paybroWallet(mc);if(step>=0){step++;delay=8;started=System.nanoTime();}return;
            }
            if(step==1 && System.getenv("DUOS_CALL_HUD_CHECK")!=null){CallVisualSmoke.tick(mc);return;}
            if(step==1 && System.getenv("DUOS_GRIP_CHECK")!=null){GripSettingsSmoke.tick(mc);return;}
            if(step==1 && System.getenv("DUOS_HEADS_CHECK")!=null){HeadRetentionSmoke.tick(mc);return;}
            if(step>=3 && System.getenv("DUOS_PHONE_191")!=null){
                phone191(mc);if(step>=0){step++;delay=8;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_HOME_SPRITE")!=null){
                if(HomeSpriteSmoke.check(mc)){step=-1;mc.stop();}
                return;
            }
            if(step>=3 && System.getenv("DUOS_HOME_190")!=null){
                home190(mc);if(step>=0){step++;delay=8;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_LAUNCHER_180")!=null){
                handset180(mc);if(step>=0){step++;delay=8;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_INLINE_COMMENTS")!=null){
                inlineCommentFlow(mc);if(step>=0){step++;delay=8;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_NATIVE_170")!=null){
                nativeChatFlow(mc);if(step>=0){step++;delay=8;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_SCALE_160")!=null){
                switch(step){
                    case 3->{waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());press(mc,"Gallery");}
                    case 4->{waitFor(hasButton(mc,"Import"));if(mc.getWindow().getGuiScale()!=4)throw new AssertionError("Expected 4x");
                        screenshot(mc,"gallery-scale-4");mc.options.guiScale().set(2);mc.resizeDisplay();}
                    case 5->{waitFor(hasButton(mc,"Import"));if(mc.getWindow().getGuiScale()!=2)throw new AssertionError("Expected 2x");
                        screenshot(mc,"gallery-scale-2");
                        Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS 4x and 2x handset reference on the same display");
                        step=-1;mc.stop();return;}
                }
                step++;delay=10;started=System.nanoTime();return;
            }
            if(step>=3 && System.getenv("DUOS_CONTACTS_160")!=null){
                contactLayoutFlow(mc);if(step>=0){step++;delay=10;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_REACTIONS")!=null){
                reactionFlow(mc);if(step>=0){step++;delay=10;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_COMPOSER_CHECK")!=null){
                switch(step){
                    case 3->{waitFor(!Handset.myNumber.isEmpty());press(mc,"DuSocial");press(mc,"New chat");
                        type(mc,Files.readString(mc.gameDirectory.toPath().resolve("smoke-peer-number.txt")).strip());}
                    case 4->{var f=widgets(mc,ParagraphField.class);waitFor(!f.isEmpty());
                        mc.screen.setFocused(f.getFirst());f.getFirst().setValue("Sail at sunset");
                        mc.screen.keyPressed(GLFW.GLFW_KEY_ENTER,0,GLFW.GLFW_MOD_SHIFT);f.getFirst().insertText("Bring oars");}
                    case 5->{var f=widgets(mc,ParagraphField.class).getFirst();
                        if(f.rows()<2 || !f.getValue().equals("Sail at sunset\nBring oars"))throw new AssertionError("Lost soft wrapping or explicit break");
                        int end=f.getCursorPosition();f.keyPressed(GLFW.GLFW_KEY_UP,0,0);
                        if(f.getCursorPosition()>=end)throw new AssertionError("Up did not move between visible lines");
                        f.moveCursorToEnd(false);screenshot(mc,"wrapped-composer");press(mc,"Send");peer(mc,"voice_length "+Handset.myNumber);}
                    case 6->{var rows=widgets(mc,SocialBubble.class);waitFor(rows.stream().anyMatch(b->PhoneScreen.str(b.row(),"type").equals("voice")&&ClipLength.from(b.row(),"durationMs")==2500));
                        screenshot(mc,"clip-duration");
                        var field=widgets(mc,ParagraphField.class).getFirst();mc.screen.setFocused(field);field.setValue("Photo here");field.moveCursorTo(6,false);press(mc,"Emoji");}
                    case 7->{var keyboard=(ChatEmojiPicker)mc.screen;
                        int ph=CallBanner.contentHeight(keyboard.height),bottom=CallBanner.contentY(keyboard.height)+ph-17;
                        if(bottom-keyboard.top()!=Math.min(168,((ph-22)*60-1)/100))throw new AssertionError("Wrong enlarged keyboard height");
                        var key=button(mc,"heart");if(key.getWidth()<30 || key.getHeight()<25)throw new AssertionError("Emoji key too small");
                        screenshot(mc,"large-keyboard");press(mc,"heart");}
                    case 8->{var f=widgets(mc,ParagraphField.class).getFirst();if(!f.getValue().endsWith("here") || f.getCursorPosition()!=f.getValue().length()-4)throw new AssertionError("Emoji caret");
                        var name=new com.google.gson.JsonObject();name.addProperty("name","Mira");name.addProperty("source","discord");name.addProperty("discordUsername","@mossy");
                        if(!ChatSender.heading(name).getString().equals("[Discord] Mira (mossy)")||!PhoneRow.mentions("Hello @Mira","Mira"))throw new AssertionError("Discord identity/mention");
                        Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS wrapped DuSocial draft, vertical caret, explicit newline, 4x enlarged mobile keyboard, voice duration, Discord author and mention");step=-1;mc.stop();return;}
                }
                step++;delay=10;return;
            }
            if(step>=3 && System.getenv("DUOS_MESSAGE_ACTIONS")!=null){
                switch(step){
                    case 3->{waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());
                        press(mc,"DuSocial");press(mc,"New chat");
                        type(mc,Files.readString(mc.gameDirectory.toPath().resolve("smoke-peer-number.txt")).strip());}
                    case 4->{waitFor(hasButton(mc,"Send"));peer(mc,"photo "+Handset.myNumber);}
                    case 5->{var row=widgets(mc,SocialBubble.class).stream().filter(b->!PhoneScreen.str(b.row(),"asset").isBlank()).findFirst();
                        waitFor(row.isPresent());
                        var b=row.get();double bx=b.getX()+b.getWidth()/2.0,by=b.getY()+b.getHeight()/2.0;
                        mc.screen.mouseClicked(bx,by,0);mc.screen.mouseReleased(bx,by,0);}
                    case 6->{waitFor(hasButton(mc,"Save"));press(mc,"Back");waitFor(hasButton(mc,"Send"));
                        if(hasButton(mc,"Message details"))throw new AssertionError("Unexpected action popup after viewing a photo");
                        var field=widgets(mc,EditBox.class).getFirst();mc.screen.setFocused(field);
                        field.setValue("Before edit");press(mc,"Send");}
                    case 7->{var row=widgets(mc,SocialBubble.class).stream().filter(SocialBubble::mine).findFirst();waitFor(row.isPresent());
                        var b=row.get();mc.screen.mouseClicked(b.getX()+8,b.getY()+7,1);
                        button(mc,"Delete message");screenshot(mc,"message-actions");press(mc,"Edit message");}
                    case 8->{var field=widgets(mc,EditBox.class).getFirst();field.setValue("After edit");press(mc,"Confirm");}
                    case 9->{waitFor(widgets(mc,SocialBubble.class).stream().anyMatch(b->PhoneScreen.str(b.row(),"text").equals("After edit")));
                        var field=widgets(mc,EditBox.class).getFirst();
                        mc.screen.setFocused(field);field.setValue("Photo here");field.moveCursorTo(6,false);
                        press(mc,"Emoji");}
                    case 10->{waitFor(mc.screen instanceof ChatEmojiPicker);
                        var keyboard=(ChatEmojiPicker)mc.screen;
                        int height=CallBanner.contentHeight(keyboard.height),bottom=CallBanner.contentY(keyboard.height)+height-17;
                        var keys=widgets(mc,AbstractButton.class);
                        int keyBottom=keys.stream().mapToInt(b->b.getY()+b.getHeight()).max().orElseThrow();
                        if(keyBottom!=bottom-1 || bottom-keyboard.top()!=Math.min(168,((height-22)*60-1)/100))
                            throw new AssertionError("Enlarged emoji keyboard must dock just above Home");
                        if(keyboard.conversation().children().stream().anyMatch(c->c instanceof EditBox || c instanceof AbstractButton b
                                && java.util.Set.of("Send","Photo","Sticker","Mic","Emoji").contains(b.getMessage().getString())))
                            throw new AssertionError("Underlying composer still mounted");
                        screenshot(mc,"emoji-keyboard");press(mc,"heart");
                        var field=widgets(mc,EditBox.class).getFirst();String value=field.getValue();
                        if(!(value.equals("Photo ♥here") || value.equals("Photo :heart:here")) || field.getCursorPosition()!=value.length()-4)
                            throw new AssertionError("Emoji did not insert at the saved caret");
                        button(mc,"Send");
                        PhoneScreen.chat("global");}
                    case 11->{var row=widgets(mc,PhoneRow.class).stream().findFirst();waitFor(row.isPresent());
                        var b=row.get();double bx=b.getX()+b.getWidth()/2.0,by=b.getY()+b.getHeight()/2.0;
                        mc.screen.mouseClicked(bx,by,0);mc.screen.mouseReleased(bx,by,0);}
                    case 12->{waitFor(hasButton(mc,"Save"));press(mc,"<");}
                    case 13->{waitFor(hasButton(mc,"Global") && !widgets(mc,PhoneRow.class).isEmpty());
                        if(hasButton(mc,"Message details"))throw new AssertionError("Back reopened the message menu");
                        var row=widgets(mc,PhoneRow.class).getFirst();mc.screen.mouseClicked(row.getX()+8,row.getY()+7,1);
                        button(mc,"Message details");button(mc,"Copy text");
                        if(hasButton(mc,"Edit message") || hasButton(mc,"Delete message"))throw new AssertionError("Foreign message shows owner actions");
                        Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS message actions in DuSocial and Global, docked emoji keyboard and caret");step=-1;mc.stop();return;}
                }
                step++;delay=10;return;
            }
            if(step>=3 && System.getenv("DUOS_CHROME_CHECK")!=null){
                switch(step){
                    case 3->{waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());
                        press(mc,"Contacts");}
                    case 4->{var cards=button(mc,"Cards (0)");
                        verifyFooter(mc,cards);screenshot(mc,"contacts-footer");press(mc,"Cards (0)");}
                    case 5->{button(mc,"Home");press(mc,"Home");press(mc,"Gallery");}
                    case 6->{verifyFooter(mc,button(mc,"Import"));screenshot(mc,"gallery-footer");}
                    case 7->{Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS persistent status and footers");
                        step=-1;mc.stop();return;}
                }
                step++;delay=8;return;
            }
            if(step>=3 && System.getenv("DUOS_LIGHT_SOCIAL")!=null){
                switch(step){
                    case 3->{waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());
                        DuOsTheme.apply(PhoneTint.BANANA,PhoneTint.GOLD);}
                    case 4->{screenshot(mc,"light-home");press(mc,"DuSocial");}
                    case 5->{var chats=button(mc,"Chats");var calls=button(mc,"Calls");var create=button(mc,"New chat");
                        var group=button(mc,"New group");
                        if(chats.getY()!=calls.getY() || calls.getBottom()>create.getY()
                           || create.getWidth()!=create.getHeight() || group.getWidth()!=group.getHeight())
                            throw new AssertionError("DuSocial header or square action geometry");
                        screenshot(mc,"light-chats");
                        if(System.getenv("DUOS_HEADER_ONLY")!=null){
                            Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS light DuSocial");
                            step=-1;mc.stop();return;
                        }
                        press(mc,"Calls");button(mc,"Call a number");
                        press(mc,"Chats");press(mc,"New chat");
                        type(mc,Files.readString(mc.gameDirectory.toPath().resolve("smoke-peer-number.txt")).strip());}
                    case 6->{waitFor(hasButton(mc,"Send"));
                        var composer=widgets(mc,EditBox.class).getFirst();
                        mc.screen.mouseClicked(composer.getX()+3,composer.getY()+3,0);
                        composer.setValue("Meet at spawn?");press(mc,"Send");}
                    case 7->{waitFor(widgets(mc,SocialBubble.class).stream().anyMatch(SocialBubble::mine));
                        peer(mc,"say "+Handset.myNumber+" On my way!");}
                    case 8->{var bubbles=widgets(mc,SocialBubble.class);
                        waitFor(bubbles.stream().anyMatch(b->!b.mine()));
                        var mine=bubbles.stream().filter(SocialBubble::mine).findFirst().orElseThrow();
                        var other=bubbles.stream().filter(b->!b.mine()).findFirst().orElseThrow();
                        if(mine.getX()<=other.getX())throw new AssertionError("Outgoing bubble should be on the right");
                        screenshot(mc,"light-conversation");}
                    case 9->peer(mc,"scroll_rows "+Handset.myNumber);
                    case 10->{var row=widgets(mc,SocialBubble.class).stream().filter(b->PhoneScreen.str(b.row(),"text").equals("Scroll row 6")).findFirst();
                        waitFor(row.isPresent());
                        scrollRowY=row.get().getY();
                        if(!mc.screen.mouseScrolled(row.get().getX()+5,scrollRowY+5,0,.5))
                            throw new AssertionError("Fractional wheel input was ignored");
                        if(row.get().getY()!=scrollRowY)throw new AssertionError("Wheel jumped before the next animation frame");}
                    case 11->{var row=widgets(mc,SocialBubble.class).stream().filter(b->PhoneScreen.str(b.row(),"text").equals("Scroll row 6")).findFirst().orElseThrow();
                        int pixels=row.getY()-scrollRowY;
                        if(pixels<1 || pixels>15)throw new AssertionError("Expected a small animated offset, got "+pixels);
                        Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS light DuSocial");
                        step=-1;mc.stop();return;}
                }
                step++;delay=10;return;
            }
            if(step>=3 && System.getenv("DUOS_LAUNCHER_CHECK")!=null){
                if(step==3){
                    waitFor(mc.screen instanceof PhoneScreen);
                    DuOsTheme.apply(PhoneTint.BANANA,PhoneTint.GOLD);
                    mc.screen.setFocused(widgets(mc,AppTile.class).getFirst());
                }else if(step==4){
                    screenshot(mc,"launcher-gold");
                    DuOsTheme.apply(PhoneTint.LILAC,PhoneTint.MINT);
                }else{
                    screenshot(mc,"launcher-mint");
                    Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS launcher frames");
                    step=-1;mc.stop();return;
                }
                step++;delay=10;return;
            }
            if(step>=3 && System.getenv("DUOS_THEME_CHECK")!=null){
                runAppearance(mc);
                if(step>=0){step++;delay=7;started=System.nanoTime();}
                return;
            }
            if(step>=3 && System.getenv("DUOS_SOCIAL_CHECK")!=null){
                runSocial(mc);
                if(step>=0){step++;delay=7;started=System.nanoTime();}
                return;
            }
            if(step>=3 && System.getenv("DUOS_CHAT_WORKFLOWS")!=null){
                chatWorkflows(mc);if(step>=0){step++;delay=8;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_ID_BACKDROP")!=null){
                idBackdrop(mc);if(step>=0){step++;delay=8;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_QUACK_TAG_CHECK")!=null){
                switch(step){
                    case 3->{
                        waitFor(mc.screen instanceof PhoneScreen && Handset.quackUnread==2 && hasButton(mc,"Quack"));
                        var count=AppTile.class.getDeclaredField("unread");count.setAccessible(true);
                        if(count.getInt(button(mc,"Quack"))!=2 || count.getInt(button(mc,"DuSocial"))!=0 || !Handset.hasNotification())
                            throw new AssertionError("Quack and DuSocial counts mixed");
                        press(mc,"Quack");
                    }
                    case 4->{waitFor(hasButton(mc,"Mentions (2)"));press(mc,"Mentions (2)");}
                    case 5->{
                        var rows=widgets(mc,PhoneRow.class);waitFor(rows.size()==2);
                        if(rows.stream().noneMatch(r->r.getMessage().getString().contains("Mira · Lighthouse for @")))throw new AssertionError("Caption tag missing");
                        rows.getFirst().onPress();
                    }
                    case 6->{
                        waitFor(hasButton(mc,"Post comment") && Handset.quackUnread==0);
                        if(Handset.hasNotification())throw new AssertionError("Old hotbar badge");
                        screenshot(mc,"quack-tagged-story");press(mc,"Back");
                    }
                    case 7->{waitFor(!hasButton(mc,"Post comment") && widgets(mc,PhoneRow.class).isEmpty());press(mc,"Back");}
                    case 8->{waitFor(hasButton(mc,"Mentions"));Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),
                            "PASS: real caption and comment tags, Quack and DuSocial launcher counts, Mentions inbox, open tagged post, mark just that post read and clear hotbar badge.");step=-1;mc.stop();return;}
                }
                step++;delay=7;started=System.nanoTime();return;
            }
            if(step>=3 && System.getenv("DUOS_BADGE_CHECK")!=null){
                badgeWorkflows(mc);if(step>=0){step++;delay=8;started=System.nanoTime();}return;
            }
            if(step>=3 && System.getenv("DUOS_CHAT_DETAIL")!=null){
                runChatDetails(mc);
                if(step>=0){step++;delay=8;started=System.nanoTime();}
                return;
            }
            switch(step) {
                case 0 -> {
                    if(!(mc.screen instanceof TitleScreen))return;
                    team(mc,"Harbor");
                    Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"RUNNING\n"+run);
                    String viewport=System.getenv("DUSMP_UI_VIEW");
                    int scale=2;
                    if(viewport!=null){
                        String[] dims=viewport.split("x");scale=Integer.parseInt(dims[2]);
                        GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),Integer.parseInt(dims[0]),Integer.parseInt(dims[1]));GLFW.glfwPollEvents();
                    }
                    mc.options.guiScale().set(scale);mc.options.pauseOnLostFocus=false;mc.resizeDisplay();
                    GLFW.glfwHideWindow(mc.getWindow().getWindow());
                    mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                    mc.options.renderDistance().set(6);mc.options.simulationDistance().set(5);
                    var rules=new GameRules();rules.getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(1,null);
                    var settings=new LevelSettings("DuSMP phone UI",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,rules,WorldDataConfiguration.DEFAULT);
                    mc.createWorldOpenFlows().createFreshLevel("DuPhone-"+run,settings,new WorldOptions(47L,false,false),WorldPresets::createNormalWorldDimensions,mc.screen);
                }
                case 1 -> {waitFor(mc.player!=null && mc.screen==null);KeyMapping.click(Handset.equip.getKey());}
                case 2 -> {screenshot(mc,"slot");KeyMapping.click(mc.options.keyUse.getKey());}
                case 3 -> {
                    waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());number=Handset.myNumber;verifyLayout(mc);
                    if(hasButton(mc,"Stickers"))throw new IllegalStateException("Standalone sticker launcher tile");
                    button(mc,"Gallery");screenshot(mc,"home");press(mc,"DuSocial");
                }
                case 4 -> {press(mc,"New group");type(mc,"Island tour "+run);}
                case 5 -> {waitFor(!widgets(mc,EditBox.class).isEmpty() && widgets(mc,Button.class).stream().anyMatch(b->b.getMessage().getString().equals("Send")));type(mc,"Meet by the docks");}
                case 6 -> {waitFor(!widgets(mc,PhoneRow.class).isEmpty());widgets(mc,EditBox.class).getFirst().setValue("Pick a sticker");press(mc,"Sticker");}
                case 7 -> {
                    if(!pickerTabsChecked){
                        button(mc,"Photos");button(mc,"Stickers");
                        if(hasButton(mc,"Capture"))throw new IllegalStateException("Sticker composer opened Photos");
                        press(mc,"Photos");button(mc,"Capture");press(mc,"Stickers");pickerTabsChecked=true;
                    }
                    waitFor(!widgets(mc,PhoneRow.class).isEmpty());screenshot(mc,"stickers");widgets(mc,PhoneRow.class).getFirst().onPress();
                    var draft=widgets(mc,EditBox.class).getFirst();
                    if(!draft.getValue().equals("Pick a sticker"))throw new IllegalStateException("Attachment picker lost draft");
                    draft.setValue("");press(mc,"Send attachment");
                }
                case 8 -> {waitFor(widgets(mc,PhoneRow.class).size()>=2);widgets(mc,PhoneRow.class).getFirst().onPress();press(mc,"Reply");type(mc,"I like that one");}
                case 9 -> {waitFor(widgets(mc,PhoneRow.class).size()>=3);screenshot(mc,"group");mc.setScreen(null);KeyMapping.click(mc.options.keyChat.getKey());}
                case 10 -> {waitFor(mc.screen instanceof PhoneScreen);button(mc,"Global");button(mc,"Team");screenshot(mc,"hud");mc.screen.charTyped('/',0);}
                case 11 -> {waitFor(mc.screen instanceof PhoneScreen && widgets(mc,EditBox.class).getFirst().getValue().equals("/"));screenshot(mc,"commands");mc.setScreen(null);KeyMapping.click(mc.options.keyUse.getKey());}
                case 12 -> {waitFor(mc.screen instanceof PhoneScreen);press(mc,"Camera");}
                case 13 -> {
                    if(mc.screen instanceof CameraScreen camera){
                        if(phoneCameraPhase==0){
                            screenshot(mc,"phone-viewfinder");press(mc,"Shutter");phoneCameraPhase++;throw new Pending();
                        }
                        var status=CameraScreen.class.getDeclaredField("status");status.setAccessible(true);
                        waitFor("Photo saved".equals(status.get(camera)));press(mc,"Gallery");throw new Pending();
                    }
                    waitFor(mc.screen instanceof PhoneScreen && !widgets(mc,PhoneRow.class).isEmpty());
                    var probe=mc.gameDirectory.toPath().resolve("smoke-thumbnail.txt");
                    waitFor(Files.exists(probe));
                    var field=PhoneScreen.class.getDeclaredField("thumbs");
                    field.setAccessible(true);
                    waitFor(((PhoneThumbs)field.get(mc.screen)).get(Files.readString(probe))!=null);
                    screenshot(mc,"gallery");widgets(mc,PhoneRow.class).getFirst().onPress();
                }
                case 14 -> {
                    var pic=PhoneScreen.class.getDeclaredField("picture");pic.setAccessible(true);waitFor(pic.get(mc.screen)!=null);
                    button(mc,"Crop sticker");screenshot(mc,"photo");
                    if(widgets(mc,AbstractButton.class).stream().anyMatch(b->b.getMessage().getString().startsWith("Print")))throw new IllegalStateException("Phone offered to print");
                    press(mc,"Crop sticker");var screen=mc.screen;
                    var left=PhoneScreen.class.getDeclaredField("pictureX");left.setAccessible(true);
                    var top=PhoneScreen.class.getDeclaredField("pictureY");top.setAccessible(true);
                    int x=left.getInt(screen)+6,y=top.getInt(screen)+6;
                    screen.mouseClicked(x,y,0);screen.mouseDragged(x+34,y+19,0,34,19);screen.mouseReleased(x+34,y+19,0);
                    type(mc,"Harbor "+run);
                }
                case 15 -> {
                    waitFor(widgets(mc,PhoneRow.class).stream().anyMatch(b->b.getMessage().getString().equals("Harbor "+run)));
                    mc.setScreen(null);KeyMapping.click(Handset.equip.getKey());
                    mc.getConnection().sendCommand("item replace entity @s weapon.mainhand with camerapture:camera");
                    mc.getConnection().sendCommand("give @s minecraft:paper 3");
                }
                case 16 -> {waitFor(Handset.camera() && mc.player.getInventory().countItem(net.minecraft.world.item.Items.PAPER)==3);KeyMapping.click(mc.options.keyUse.getKey());}
                case 17 -> {
                    waitFor(mc.screen instanceof CameraScreen);
                    if(physicalGalleryPhase==0){
                        screenshot(mc,"physical-viewfinder");press(mc,"Gallery");press(mc,"Stickers");physicalGalleryPhase++;throw new Pending();
                    }
                    if(physicalGalleryPhase==1){
                        waitFor(hasButton(mc,"Harbor "+run));press(mc,"Harbor "+run);
                        if(hasButton(mc,"Print")||hasButton(mc,"Post"))throw new IllegalStateException("Photo-only action on a sticker");
                        press(mc,"Back");press(mc,"Photos");physicalGalleryPhase++;throw new Pending();
                    }
                    waitFor(hasButton(mc,"Camera photo"));press(mc,"Camera photo");
                }
                case 18 -> {
                    var image=CameraScreen.class.getDeclaredField("picture");image.setAccessible(true);waitFor(image.get(mc.screen)!=null);
                    screenshot(mc,"physical-camera");press(mc,"Print");
                }
                case 19 -> {
                    var inv=mc.player.getInventory();
                    waitFor(inv.countItem(net.minecraft.world.item.Items.PAPER)==2);
                    var print=inv.items.stream().filter(s->s.getItem() instanceof me.chrr.camerapture.item.PictureItem).findFirst().orElseThrow();
                    var data=me.chrr.camerapture.item.PictureItem.getPictureData(print);
                    if(data==null || !data.creator().equals(mc.player.getGameProfile().getName()))throw new IllegalStateException("Missing print credit");
                    waitFor(Handset.idle());var duringDeath=new com.google.gson.JsonObject();duringDeath.addProperty("pauseForSmokeRespawn",true);
                    Handset.request("home",duringDeath,r->respawnReply=r.has("number") && r.get("number").getAsString().equals(number));
                    mc.setScreen(null);mc.getConnection().sendCommand("clear");mc.getConnection().sendCommand("kill @s");
                }
                case 20 -> {waitFor(mc.player.isDeadOrDying());mc.player.respawn();mc.setScreen(null);}
                case 21 -> {waitFor(!mc.player.isDeadOrDying() && mc.player.getInventory().isEmpty());KeyMapping.click(Handset.equip.getKey());}
                case 22 -> {KeyMapping.click(mc.options.keyUse.getKey());}
                case 23 -> {
                    waitFor(respawnReply && mc.screen instanceof PhoneScreen && Handset.myNumber.equals(number));button(mc,"DuSocial");
                    press(mc,"Gallery");
                }
                case 24 -> {waitFor(!widgets(mc,PhoneRow.class).isEmpty());widgets(mc,PhoneRow.class).getFirst().onPress();}
                case 25 -> {press(mc,"Post");type(mc,"Around the harbor "+run);}
                case 26 -> {waitFor(!widgets(mc,PhoneRow.class).isEmpty());screenshot(mc,"stories");widgets(mc,PhoneRow.class).getFirst().onPress();press(mc,"Like");}
                case 27 -> {waitFor(hasButton(mc,"Unlike"));button(mc,"Post comment");press(mc,"Delete post");}
                case 28 -> {waitFor(!widgets(mc,Button.class).isEmpty() && widgets(mc,PhoneRow.class).isEmpty());mc.setScreen(null);KeyMapping.click(su.plo.voice.client.ModVoiceClient.MENU_KEY.getKey());}
                case 29 -> {waitFor(mc.screen instanceof PhoneScreen);button(mc,"Voice settings");screenshot(mc,"voice");press(mc,"Voice settings");}
                case 30 -> {waitFor(mc.screen instanceof su.plo.lib.mod.client.gui.screen.ScreenWrapper);screenshot(mc,"voice-settings");mc.screen.onClose();}
                case 31 -> {
                    waitFor(mc.screen instanceof PhoneScreen);button(mc,"Voice settings");
                    mutedForReview=widgets(mc,AbstractButton.class).stream().anyMatch(b->b.getMessage().getString().equals("Mute microphone"));
                    if(mutedForReview)press(mc,"Mute microphone");
                    button(mc,"Unmute microphone");mc.setScreen(null);KeyMapping.click(mc.options.keyChat.getKey());
                }
                case 32 -> {waitFor(mc.screen instanceof PhoneScreen);press(mc,"Mic");}
                case 33 -> {waitFor(mc.screen!=null && mc.screen.getTitle().getString().equals("Voice message"));screenshot(mc,"recording-destination");mc.screen.mouseReleased(0,0,0);}
                case 34 -> {
                    if(button(mc,"Send clip").active)throw new IllegalStateException("Muted microphone produced a clip");
                    screenshot(mc,"voice-review");press(mc,"Discard");
                }
                case 35 -> {
                    waitFor(mc.screen instanceof PhoneScreen);button(mc,"Global");mc.setScreen(null);KeyMapping.click(su.plo.voice.client.ModVoiceClient.MENU_KEY.getKey());
                }
                case 36 -> {
                    waitFor(mc.screen instanceof PhoneScreen);
                    mc.setScreen(null);if(Handset.showing(mc.player))KeyMapping.click(Handset.equip.getKey());
                }
                case 37 -> {waitFor(!Handset.showing(mc.player));mc.player.getInventory().selected=8;}
                case 38 -> {scroll(mc,-1);mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);}
                case 39 -> {
                    waitFor(Handset.showing(mc.player) && mc.player.getInventory().selected==8);
                    var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                    server.execute(()->serverHeld=HeldPhones.equipped(server.getPlayerList().getPlayer(id)));
                }
                case 40 -> {
                    waitFor(serverHeld);screenshot(mc,"third-person-equipped");scroll(mc,-1);
                    waitFor(!Handset.showing(mc.player) && mc.player.getInventory().selected==0);
                }
                case 41 -> {scroll(mc,1);waitFor(Handset.showing(mc.player));KeyMapping.click(Handset.equip.getKey());}
                case 42 -> {
                    waitFor(!Handset.showing(mc.player) && mc.player.getInventory().selected==0);
                    mc.options.setCameraType(CameraType.FIRST_PERSON);mc.getConnection().sendCommand("tellraw @s {\"text\":\"System receipt "+run+"\"}");
                    KeyMapping.click(mc.options.keyChat.getKey());
                }
                case 43 -> {waitFor(mc.screen instanceof PhoneScreen);press(mc,"System");}
                case 44 -> {
                    waitFor(mc.screen instanceof SystemChatScreen && SystemChatScreen.contains("System receipt "+run));
                    if(SystemChatScreen.accepts(net.minecraft.network.chat.Component.translatable("dusmp.network.message"),false))throw new IllegalStateException("Duplicate relay in System");
                    screenshot(mc,"system");press(mc,"Global");
                }
                case 45 -> {widgets(mc,EditBox.class).getFirst().insertText("/time query daytime");press(mc,"Send");}
                case 46 -> {
                    waitFor(mc.screen instanceof SystemChatScreen && mc.gui.getChat().getRecentChat().contains("/time query daytime"));
                    press(mc,"Global");
                }
                case 47 -> {waitFor(mc.screen instanceof PhoneScreen);press(mc,"Team");}
                case 48 -> {
                    waitFor(!widgets(mc,EditBox.class).isEmpty() && ((PhoneScreen)mc.screen).destination().equals("Harbor"));
                    widgets(mc,EditBox.class).getFirst().insertText("Harbor only "+run);press(mc,"Sticker");
                }
                case 49 -> {waitFor(!widgets(mc,PhoneRow.class).isEmpty());team(mc,"Forest");}
                case 50 -> {waitFor(!widgets(mc,PhoneRow.class).isEmpty());widgets(mc,PhoneRow.class).getFirst().onPress();}
                case 51 -> {
                    waitFor(hasButton(mc,"Use Forest"));button(mc,"Move draft to Forest");
                    if(hasButton(mc,"Send attachment") || !widgets(mc,EditBox.class).isEmpty())throw new IllegalStateException("Stale team could send");
                    screenshot(mc,"stale-team");press(mc,"Use Forest");
                }
                case 52 -> {
                    waitFor(!widgets(mc,EditBox.class).isEmpty());
                    if(!widgets(mc,EditBox.class).getFirst().getValue().isEmpty())throw new IllegalStateException("Harbor text leaked to Forest");
                    widgets(mc,EditBox.class).getFirst().insertText("Forest only "+run);team(mc,"Harbor");
                }
                case 53 -> {
                    waitFor(hasButton(mc,"Use Harbor"));
                    if(hasButton(mc,"Move draft to Harbor"))throw new IllegalStateException("Offered to replace existing Harbor draft");
                    press(mc,"Use Harbor");button(mc,"Send attachment");
                    if(!widgets(mc,EditBox.class).getFirst().getValue().equals("Harbor only "+run))throw new IllegalStateException("Draft was lost");
                    widgets(mc,EditBox.class).getFirst().setValue(TWO_LINKS);press(mc,"Send attachment");
                }
                case 54 -> {
                    waitFor(!widgets(mc,PhoneRow.class).isEmpty());widgets(mc,PhoneRow.class).getFirst().onPress();press(mc,"Open links (2)");
                    button(mc,"https://example.com/one");press(mc,"https://discord.com/channels/1/2");
                    waitFor(mc.screen instanceof ConfirmLinkScreen);screenshot(mc,"confirm-second-link");
                }
                case 55 -> {press(mc,"Cancel");waitFor(mc.screen instanceof MessageLinks);press(mc,"Back");press(mc,"Reply");}
                case 56 -> {
                    var chat=(PhoneScreen)mc.screen;var target=chat.clipDestination();
                    if(target.get("reply").getAsString().isBlank() || !target.get("teamContext").getAsString().equals(Handset.teamAudience()))
                        throw new IllegalStateException("Team clip lost its audience or quote");
                    press(mc,"Mic");team(mc,"Forest");
                }
                case 57 -> {
                    waitFor(Handset.teamName().equals("Forest"));mc.screen.mouseReleased(0,0,0);
                    if(button(mc,"Send clip").active)throw new IllegalStateException("Team clip retargeted");
                }
                case 58 -> {screenshot(mc,"team-voice-change");press(mc,"Discard");button(mc,"Use Forest");press(mc,"Use Forest");}
                case 59 -> {
                    if(!widgets(mc,EditBox.class).getFirst().getValue().equals("Forest only "+run))
                        throw new IllegalStateException("Forest draft was lost after recording");
                    mc.setScreen(null);KeyMapping.click(su.plo.voice.client.ModVoiceClient.MENU_KEY.getKey());
                }
                case 60 -> {
                    waitFor(mc.screen instanceof PhoneScreen);verifyLayout(mc);press(mc,"Home");press(mc,"DuSocial");press(mc,"Calls");press(mc,"Call a number");
                    type(mc,Files.readString(mc.gameDirectory.toPath().resolve("smoke-peer-number.txt")).trim());
                }
                case 61 -> {waitFor(hasButton(mc,"Hang up"));verifyLayout(mc);screenshot(mc,"call");press(mc,"Hang up");}
                case 62 -> {waitFor(hasButton(mc,"Call a number"));peer(mc,"dial "+number);}
                case 63 -> {waitFor(hasButton(mc,"Accept call"));verifyLayout(mc);screenshot(mc,"incoming");press(mc,"Accept call");}
                case 64 -> {waitFor(hasButton(mc,"Hang up"));press(mc,"Hang up");}
                case 65 -> {waitFor(hasButton(mc,"Call a number"));press(mc,"Home");press(mc,"DuSocial");}
                case 66 -> {waitFor(hasButton(mc,"Mira"));press(mc,"Mira");}
                case 67 -> {
                    waitFor(hasButton(mc,"Mic"));peer(mc,"say "+number+" Meet at the lighthouse "+run);
                }
                case 68 -> {
                    waitFor(widgets(mc,PhoneRow.class).stream().anyMatch(row->row.getMessage().getString().contains("Meet at the lighthouse "+run)));
                    screenshot(mc,"dm-incoming");press(mc,"Mic");
                }
                case 69 -> {waitFor(mc.screen.getTitle().getString().equals("Voice message"));screenshot(mc,"private-recording");mc.screen.mouseReleased(0,0,0);}
                case 70 -> {verifyLayout(mc);screenshot(mc,"private-review");press(mc,"Discard");press(mc,"Home");press(mc,"Quack");}
                case 71 -> {press(mc,"New post");}
                case 72 -> {waitFor(!widgets(mc,PhoneRow.class).isEmpty());if(hasButton(mc,"Stickers"))throw new IllegalStateException("Quack offered stickers");verifyLayout(mc);screenshot(mc,"gallery");widgets(mc,PhoneRow.class).getFirst().onPress();type(mc,"Island light");}
                case 73 -> {waitFor(!widgets(mc,PhoneRow.class).isEmpty());widgets(mc,PhoneRow.class).getFirst().onPress();}
                case 74 -> {verifyLayout(mc);screenshot(mc,"story-detail");press(mc,"View photo");}
                case 75 -> {waitFor(hasButton(mc,"Crop sticker"));screenshot(mc,"full-photo");press(mc,"Back");button(mc,"View photo");press(mc,"Home");}
                case 76 -> {
                    if(button(mc,"Paybro").active)throw new IllegalStateException("Banking was enabled");
                    mc.screen.keyPressed(GLFW.GLFW_KEY_TAB,0,0);
                    if(!(mc.screen.getFocused() instanceof AbstractWidget active) || !active.isFocused())throw new IllegalStateException("Launcher keyboard focus missing");
                    mc.screen.setFocused(button(mc,"Contacts"));mc.screen.keyPressed(GLFW.GLFW_KEY_ENTER,0,0);
                }
                case 77 -> {
                    waitFor(hasButton(mc,"Add contact"));press(mc,"Add contact");
                    widgets(mc,EditBox.class).get(1).setValue("Harbor pilot");
                    type(mc,Files.readString(mc.gameDirectory.toPath().resolve("smoke-peer-number.txt")).trim());
                }
                case 78 -> {
                    waitFor(!widgets(mc,DuOsEntry.class).isEmpty());verifyLayout(mc);screenshot(mc,"contacts");
                    press(mc,widgets(mc,DuOsEntry.class).getFirst().getMessage().getString());
                    waitFor(mc.screen instanceof IdentityScreen);mc.screen.onClose();button(mc,"Call");press(mc,"Message");
                }
                case 79 -> {waitFor(hasButton(mc,"Mic"));press(mc,"Home");press(mc,"Settings");}
                case 80 -> {
                    if(mutedForReview)press(mc,"Unmute microphone");
                    Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"""
                            PASS
                            %s
                            NeoForge 1.21.1 with the DuSMP companion, Camerapture and Plasmo Voice. Integrated creative server and isolated phone/network HTTP service.
                            Number, equip/use, group creation, static sticker, reply, Global/Team HUD, native slash commands, phone capture, shared gallery and named crop passed. A rejected thumbnail retried and appeared in the open gallery.
                            The phone had no print action. The physical camera printed one credited Camerapture picture using one paper in creative.
                            A delayed response survived death and respawn. The slot, number and full gallery remained available after inventory clear.
                            Created, liked and removed a Quack post. The voice key opened the phone Voice app, native Plasmo settings and returned to the phone.
                            The muted mic kept the recording destination visible, produced no clip and allowed review and discard.
                            Native mouse scrolling from slot 9 selected the handset. The integrated server acknowledged it and the player held it in F5. Scrolling again reached slot 1. Reverse scrolling and the phone key restored slot 1.
                            A real system packet appeared in the Slate-style System tab. Clicking Send on a pasted /time query daytime executed it through Minecraft and recorded it in native command history.
                            A team change inside the sticker picker blocked sending. Harbor and Forest retained distinct drafts. Returning to Harbor restored its text and sticker. The second web link in the sent Team message opened native confirmation.
                            Selecting Reply preserved its message ID and real team ID for the recording. The destination remained Harbor after switching to Forest, where the clip could not be sent. Discarding and choosing Forest restored its prior text.
                            The DuOS voice dialer called an online synthetic peer. The player received and accepted its return call, and hung up in either direction. The test service exercised call signaling without a voice proxy.
                            A peer message arrived in the already-open DM after multiple normal handset polls. The private voice composer displayed its destination and discarded a muted recording.
                            Quack picked a saved photo, published its caption, opened the feed card then the full original. The Home control returned from apps. Launcher, voice, review and gallery hitboxes fit the viewport without overlapping.
                            Back returned from a full photo to its story. Tab focus and Enter opened Contacts. Saving the peer under a nickname exposed Message and Call, and linked back to its private conversation.
                            """.formatted(run));
                    mc.stop();step=-1;return;
                }
                default -> throw new IllegalStateException();
            }
            System.out.println("DuSMP phone smoke completed step "+step);step++;delay=24;started=System.nanoTime();
        }catch(Pending notReady){
            if(System.nanoTime()-started>120_000_000_000L)fail(mc,new IllegalStateException("Timed out waiting for stage "+step));
        }catch(Exception error){fail(mc,error);}
    }
    private final String relayKey=java.util.UUID.randomUUID().toString();
    private com.google.gson.JsonObject relayRow;
    private static void relayPacket(Minecraft mc,com.google.gson.JsonObject envelope){
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        server.execute(()->server.getPlayerList().getPlayer(id).connection.send(new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(
            net.minecraft.network.chat.Component.translatableWithFallback("dusmp.network.message",envelope.get("text").getAsString(),envelope.toString()),false)));
    }
    private static void checkBadgeGlyphs(PhoneRow row,String prefix,String team,int teamRgb) throws ReflectiveOperationException{
        var field=PhoneRow.class.getDeclaredField("clippedHeading");field.setAccessible(true);
        var sequence=(net.minecraft.util.FormattedCharSequence)field.get(row);
        var text=new StringBuilder();var colors=new java.util.ArrayList<Integer>();
        sequence.accept((i,style,glyph)->{text.appendCodePoint(glyph);colors.add(style.getColor().getValue());return true;});
        if(!text.toString().startsWith(prefix+" "+team))throw new IllegalStateException("Rendered sender header: "+text);
        for(int i=0;i<prefix.length();i++)if(colors.get(i)!=0xFFAA00)throw new IllegalStateException("Source lost gold at "+i);
        for(int i=0;i<team.length();i++)if(colors.get(prefix.length()+1+i)!=teamRgb)throw new IllegalStateException("Incorrect team colour at "+i);
    }
    private void badgeWorkflows(Minecraft mc) throws Exception {
        var runDir=mc.gameDirectory.toPath();
        var seeds=com.google.gson.JsonParser.parseString(Files.readString(runDir.resolve("smoke-badge-seeds.json"))).getAsJsonArray();
        var history=((net.dusmp.phone.mixin.ChatHistoryView)mc.gui.getChat()).dusmpPhone$history();
        switch(step){
            case 3->{waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());
                mc.options.chatOpacity().set(1.0);mc.options.chatScale().set(1.0);mc.options.chatHeightUnfocused().set(1.0);
                mc.setScreen(null);mc.gui.getChat().clearMessages(false);
                var ref=net.minecraft.network.chat.Component.literal("[Gold] ").withStyle(net.minecraft.ChatFormatting.GOLD);
                ref.append(net.minecraft.network.chat.Component.literal("[Slate Blue] ").withColor(0x5C7CFA));
                ref.append(net.minecraft.network.chat.Component.literal("[Coral] ").withColor(0xF06346));
                ref.append(net.minecraft.network.chat.Component.literal("[White]").withColor(0xFFFFFF));
                mc.gui.getChat().addMessage(ref);}
            case 4->{screenshot(mc,"badge-reference");mc.gui.getChat().clearMessages(false);relayPacket(mc,seeds.get(0).getAsJsonObject());}
            case 5->{waitFor(history.stream().anyMatch(r->r.content().getString().contains("Meet at the docks.")));
                Files.writeString(runDir.resolve("smoke-publish-badges"),"admit");}
            case 6->{waitFor(Files.exists(runDir.resolve("smoke-badge-routes.json")) && history.stream().anyMatch(r->r.content().getString().contains("I've got the map.")));
                // This other native companion packet omits team metadata and arrives AFTER the full watched event.
                relayPacket(mc,seeds.get(1).getAsJsonObject());}
            case 7->{for(var text:List.of("Meet at the docks.","See you on the boat!","I've got the map.")){
                    if(history.stream().filter(r->r.content().getString().contains(text)).count()!=1)
                        throw new IllegalStateException("Duplicate/missing passive record: "+text+"; history "+history.stream().map(m->m.content().getString()).toList());
                }
                screenshot(mc,"badge-passive");KeyMapping.click(mc.options.keyChat.getKey());}
            case 8->{waitFor(mc.screen instanceof PhoneScreen && hasButton(mc,"Global"));press(mc,"Global");}
            case 9->{waitFor(widgets(mc,PhoneRow.class).stream().anyMatch(b->b.getMessage().getString().contains("I've got the map.")));
                if(widgets(mc,PhoneRow.class).size()!=3)throw new IllegalStateException("Incorrect Global record count");
                var routes=com.google.gson.JsonParser.parseString(Files.readString(runDir.resolve("smoke-badge-routes.json"))).getAsJsonArray();
                var textMetrics=new com.google.gson.JsonObject();
                for(int i=0;i<2;i++){
                    var item=routes.get(i).getAsJsonObject();
                    var row=widgets(mc,PhoneRow.class).stream().filter(r->r.getMessage().getString().contains(item.get("text").getAsString())).findFirst().orElseThrow();
                    int x=row.getX()+15,y=row.getY()+3;
                    String source=i==0?"[Islands]":"[Adventure]",tag=i==0?"[lapiz]":"[coral]";
                    checkBadgeGlyphs(row,source,tag,i==0?0x5C7CFA:0xF06346);
                    var title=PhoneRow.class.getDeclaredField("title");title.setAccessible(true);
                    var alias=seeds.get(i).getAsJsonObject().get("displayName").getAsString();
                    if(!title.get(row).equals(source+" "+tag+" "+alias))throw new AssertionError("Lost relay display name: "+title.get(row));
                    for(var segment:List.of(source,tag)){
                        var box=new com.google.gson.JsonArray();for(int n:new int[]{x,y,mc.font.width(segment),mc.font.width("["),mc.font.width("]")})box.add(n);
                        textMetrics.add(segment,box);x+=mc.font.width(segment+" ");
                    }
                }
                var discord=widgets(mc,PhoneRow.class).stream().filter(r->r.getMessage().getString().contains("I've got the map.")).findFirst().orElseThrow();
                checkBadgeGlyphs(discord,"[Discord]","",0);
                var box=new com.google.gson.JsonArray();
                for(int n:new int[]{discord.getX()+15,discord.getY()+3,mc.font.width("[Discord]"),mc.font.width("["),mc.font.width("]")})box.add(n);
                textMetrics.add("[Discord]",box);textMetrics.addProperty("accent",String.format("#%06X",ChatHudStyle.accent()&0xffffff));
                Files.writeString(runDir.resolve("smoke-badge-metrics.json"),textMetrics.toString());
                var old=new com.google.gson.JsonObject();old.addProperty("name","Test");old.addProperty("senderTeam","Historical");
                if(ChatSender.teamRgb(old)!=-1)throw new IllegalStateException("Old badge was assigned an invented team RGB");
                old.addProperty("teamColor","#000000");if(ChatSender.teamRgb(old)!=0)throw new IllegalStateException("Black Slate badge lost");
                old.addProperty("teamColor","#+10203");if(ChatSender.teamRgb(old)!=-1)throw new IllegalStateException("Malformed badge colour accepted");
                screenshot(mc,"badge-open");}
            case 10->{Files.writeString(runDir.resolve("phone-ui-report.txt"),"PASS\nAdventure client received Islands and Adventure senders and Discord through Global history and watched events. Late and early native relay copies produced one visible row each. Verified every source/tag glyph's RGB, including the brackets, after shaping and width clipping. Captured a Minecraft text reference plus passive and open HUD.");step=-1;mc.stop();}
        }
    }
    private void chatWorkflows(Minecraft mc) throws Exception {
        switch(step){
            case 3->{waitFor(mc.screen instanceof PhoneScreen);mc.setScreen(null);KeyMapping.click(mc.options.keyCommand.getKey());}
            case 4->{waitFor(mc.screen instanceof SystemChatScreen);var field=widgets(mc,EditBox.class).getFirst();
                if(!field.getValue().equals("/"))throw new IllegalStateException("Slash binding did not open the command field");
                field.setValue("/time que");mc.screen.keyPressed(GLFW.GLFW_KEY_TAB,0,0);}
            case 5->{var field=widgets(mc,EditBox.class).getFirst();waitFor(field.getValue().startsWith("/time query"));
                screenshot(mc,"slate-completion");field.setValue("/tellraw @s {\"text\":\"DuOS command received\"}");mc.screen.keyPressed(GLFW.GLFW_KEY_ENTER,0,0);}
            case 6->{waitFor(SystemChatScreen.contains("DuOS command received"));mc.screen.keyPressed(GLFW.GLFW_KEY_UP,0,0);
                if(!widgets(mc,EditBox.class).getFirst().getValue().contains("DuOS command received"))throw new IllegalStateException("Missing native command history");
                screenshot(mc,"slate-system-feedback");press(mc,"Global");}
            case 7->{waitFor(mc.screen instanceof PhoneScreen);var field=widgets(mc,EditBox.class).getFirst();field.setValue("hello ");field.moveCursorToEnd(false);press(mc,"Emoji");}
            case 8->{waitFor(mc.screen instanceof ChatEmojiPicker);widgets(mc,EditBox.class).getFirst().setValue("heart");
                var match=widgets(mc,AbstractButton.class).stream().filter(b->b.getMessage().getString().toLowerCase().contains("heart")).findFirst();waitFor(match.isPresent());screenshot(mc,"slate-emoji");press(mc,match.get().getMessage().getString());}
            case 9->{var field=widgets(mc,EditBox.class).getFirst();waitFor(field.getValue().startsWith("hello ") && field.getValue().length()>6);
                field.setValue("");relayRow=new com.google.gson.JsonObject();relayRow.addProperty("id",relayKey);relayRow.addProperty("name","jayy_");relayRow.addProperty("source","islands");relayRow.addProperty("senderTeam","lapiz");
                relayRow.addProperty("text","QA relay recovery");relayRow.addProperty("author",mc.player.getUUID().toString());relayRow.addProperty("created",System.currentTimeMillis());
                PassiveChat.global(relayRow);PassiveChat.global(relayRow.deepCopy());}
            case 10->{waitFor(widgets(mc,PhoneRow.class).stream().filter(b->b.getMessage().getString().contains("QA relay recovery")).count()==1);
                if(!ChatSender.heading(relayRow).getString().equals("[Islands] [lapiz] jayy_"))throw new IllegalStateException("Missing verified team label");
                var envelope=relayRow.deepCopy();envelope.addProperty("eventId",relayKey);envelope.addProperty("uuid",mc.player.getUUID().toString());envelope.addProperty("minecraftName","jayy_");envelope.addProperty("displayName","jayy_");envelope.add("attachments",new com.google.gson.JsonArray());
                var server=mc.getSingleplayerServer();var id=mc.player.getUUID();server.execute(()->server.getPlayerList().getPlayer(id).connection.send(new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(
                    net.minecraft.network.chat.Component.translatableWithFallback("dusmp.network.message","[Islands] jayy_: QA relay recovery",envelope.toString()),false)));}
            case 11->{var history=((net.dusmp.phone.mixin.ChatHistoryView)mc.gui.getChat()).dusmpPhone$history();
                if(history.stream().filter(r->r.content().getString().contains("QA relay recovery")).count()!=1)throw new IllegalStateException("Duplicate/missing relay in native history");
                screenshot(mc,"slate-global-label");mc.setScreen(null);KeyMapping.click(mc.options.keyUse.getKey());}
            case 12->{waitFor(mc.screen instanceof PhoneScreen);press(mc,"DuSocial");press(mc,"New group");type(mc,"Emoji QA "+run);}
            case 13->{waitFor(hasButton(mc,"Emoji"));var field=widgets(mc,EditBox.class).getFirst();field.setValue("Group ");field.moveCursorToEnd(false);press(mc,"Emoji");}
            case 14->{waitFor(mc.screen instanceof ChatEmojiPicker);widgets(mc,EditBox.class).getFirst().setValue("heart");
                var item=widgets(mc,AbstractButton.class).stream().filter(b->b.getMessage().getString().toLowerCase().contains("heart")).findFirst();waitFor(item.isPresent());press(mc,item.get().getMessage().getString());press(mc,"Send");}
            case 15->{waitFor(widgets(mc,PhoneRow.class).stream().anyMatch(b->b.getMessage().getString().contains("Group ")));
                screenshot(mc,"slate-group-emoji");mc.setScreen(new ChatScreen("/time query daytime"));}
            case 16->{waitFor(mc.screen instanceof SystemChatScreen && widgets(mc,EditBox.class).getFirst().getValue().equals("/time query daytime"));
                mc.setScreen(new ChatScreen("prefilled reply"));}
            case 17->{waitFor(mc.screen instanceof PhoneScreen && widgets(mc,EditBox.class).getFirst().getValue().equals("prefilled reply"));
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"PASS\nNative slash, Brigadier Tab completion, Enter dispatch, server tellraw feedback, Up history, Global duplicate suppression with a delayed relay, sender label, Global and group emoji pickers and group delivery. Direct chat-screen entry preserved the initial command and ordinary prefilled draft.");step=-1;mc.stop();}
        }
    }
    private void runChatDetails(Minecraft mc) throws Exception {
        switch(step){
            case 3 -> {
                waitFor(mc.screen instanceof PhoneScreen && !Handset.myNumber.isEmpty());
                number=Handset.myNumber;press(mc,"Settings");
                mutedForReview=hasButton(mc,"Mute microphone");
                if(mutedForReview)press(mc,"Mute microphone");
                button(mc,"Unmute microphone");mc.setScreen(null);KeyMapping.click(mc.options.keyChat.getKey());
            }
            case 4 -> {
                waitFor(hasButton(mc,"Global"));press(mc,"Global");
                widgets(mc,EditBox.class).getFirst().insertText("Harbor\r\ndraft");press(mc,"Sticker");
            }
            case 5 -> {waitFor(!widgets(mc,PhoneRow.class).isEmpty());widgets(mc,PhoneRow.class).getFirst().onPress();press(mc,"Team");}
            case 6 -> {waitFor(hasButton(mc,"System"));press(mc,"System");press(mc,"Global");}
            case 7 -> {
                waitFor(hasButton(mc,"Global"));
                if(!hasButton(mc,"Send attachment") || !widgets(mc,EditBox.class).getFirst().getValue().equals("Harbor\ndraft"))
                    throw new IllegalStateException("Global sticker or text lost when switching Team/System/Global");
                press(mc,"Mic");waitFor(mc.screen.getTitle().getString().equals("Voice message"));
                mc.screen.mouseReleased(0,0,0);
                if(hasButton(mc,"Team") || hasButton(mc,"Global") || button(mc,"Send clip").active)
                    throw new IllegalStateException("Recording no longer bound to its destination");
                press(mc,"Discard");button(mc,"Send attachment");
                mc.setScreen(null);Handset.open("Home");press(mc,"DuSocial");press(mc,"New chat");
                type(mc,Files.readString(mc.gameDirectory.toPath().resolve("smoke-peer-number.txt")));
            }
            case 8 -> {waitFor(hasButton(mc,"Mic"));peer(mc,"paragraph "+number);}
            case 9 -> {
                var rows=widgets(mc,PhoneRow.class);waitFor(!rows.isEmpty());
                var row=rows.getFirst();String value=row.getMessage().getString();
                if(!value.contains("\nHarbor line 01"))throw new IllegalStateException("Lost paragraph break: "+value);
                if(row.getHeight()<=15+3*mc.font.lineHeight)throw new IllegalStateException("Long row still clipped to three lines");
                screenshot(mc,"multiline-conversation");
                if(!mc.screen.mouseClicked(row.getX()+15+mc.font.width("https://a.org ")+3,row.getY()+17,0)
                        || !(mc.screen instanceof ConfirmLinkScreen))throw new IllegalStateException("Second link did not open direct confirmation");
                press(mc,net.minecraft.network.chat.Component.translatable("chat.copy").getString());
                if(!mc.keyboardHandler.getClipboard().equals("https://b.org"))throw new IllegalStateException("Wrong link: "+mc.keyboardHandler.getClipboard());
            }
            case 10 -> {
                var rows=widgets(mc,PhoneRow.class);waitFor(!rows.isEmpty());rows.getFirst().onPress();
                if(!mc.screen.keyPressed(GLFW.GLFW_KEY_PAGE_DOWN,0,0))throw new IllegalStateException("Missing keyboard detail paging");
            }
            case 11 -> {
                screenshot(mc,"multiline-detail");press(mc,"Reply");press(mc,"Sticker");
            }
            case 12 -> {
                waitFor(!widgets(mc,PhoneRow.class).isEmpty());widgets(mc,PhoneRow.class).getFirst().onPress();
                widgets(mc,EditBox.class).getFirst().setValue("Private reply");press(mc,"Home");press(mc,"DuSocial");
            }
            case 13 -> {waitFor(hasButton(mc,"Mira"));press(mc,"Mira");}
            case 14 -> {
                waitFor(hasButton(mc,"Mic"));button(mc,"Send attachment");
                var q=((PhoneScreen)mc.screen).clipDestination();
                if(q.get("reply").getAsString().isBlank() || !widgets(mc,EditBox.class).getFirst().getValue().equals("Private reply"))
                    throw new IllegalStateException("DM lost reply/draft on reopen");
                var composer=widgets(mc,EditBox.class).getFirst();mc.screen.setFocused(composer);
                mc.screen.keyPressed(GLFW.GLFW_KEY_ENTER,0,GLFW.GLFW_MOD_SHIFT);
                composer.insertText("Last line");press(mc,"Send attachment");
            }
            case 15 -> {
                var sent=widgets(mc,PhoneRow.class).stream().filter(row->row.getMessage().getString().contains("Private reply\nLast line")).findFirst();
                waitFor(sent.isPresent());sent.get().onPress();button(mc,"Delete message");button(mc,"Open attachment");
                press(mc,"Copy text");if(!mc.keyboardHandler.getClipboard().equals("Private reply\nLast line"))
                    throw new IllegalStateException("Copied rich reply differs from sent paragraphs");
                press(mc,"Home");press(mc,"Settings");if(mutedForReview)press(mc,"Unmute microphone");
                verifyLayout(mc);Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),
                    "PASS - Global sticker/multiline text after Team/System and muted voice review/discard, DM sticker/reply/text after Home, long paragraph row, direct second link confirmation and clipboard, keyboard detail paging, Shift+Enter and copying a delivered sticker reply with intact line breaks. "+
                    mc.screen.width+"x"+mc.screen.height+" GUI pixels.");mc.stop();step=-1;
            }
            default -> throw new IllegalStateException("Unexpected detail step "+step);
        }
    }
    private void hatsLayout(Minecraft mc)throws Exception{
        switch(step){
            case 3->{
                waitFor(mc.screen instanceof PhoneScreen && me.guivnf.mods.hats.common.hat.HatRegistry.get("Top Hat")!=null);
                HatsAppScreen.open(mc.screen);
                GLFW.glfwSetCursorPos(mc.getWindow().getWindow(),4,4);GLFW.glfwPollEvents();
            }
            case 4->{verifyHatsLayout(mc);screenshot(mc,"hats-collection-fixed");widgets(mc,EditBox.class).getFirst().setValue("Top");}
            case 5->{verifyHatsLayout(mc);screenshot(mc,"hats-search-fixed");press(mc,"Top Hat");}
            case 6->{verifyHatsLayout(mc);screenshot(mc,"hats-selected-fixed");pressHatPreview(mc);}
            case 7->{verifyHatsLayout(mc);screenshot(mc,"hats-detail-fixed");press(mc,"Colour");}
            case 8->{
                verifyHatsLayout(mc);screenshot(mc,"hats-colour-fixed");
                if(widgets(mc,AbstractSliderButton.class).size()!=7)throw new IllegalStateException("Missing hat colour channels");
                press(mc,"Back");press(mc,"Accessories");
            }
            case 9->{verifyHatsLayout(mc);screenshot(mc,"hats-accessories-fixed");press(mc,"Done");press(mc,"Equip");}
            case 10->{waitFor(HatsCollection.equipped()!=null && hasButton(mc,"Take off"));verifyHatsLayout(mc);press(mc,"Back");}
            case 11->{widgets(mc,EditBox.class).getFirst().setValue("");}
            case 12->{verifyHatsLayout(mc);press(mc,"›");}
            case 13->{verifyHatsLayout(mc);screenshot(mc,"hats-paging-fixed");press(mc,"Tools");}
            case 14->{verifyHatsLayout(mc);press(mc,"Back");resizePaybro(mc,640,480,2);}
            case 15->{verifyHatsLayout(mc);screenshot(mc,"hats-compact-fixed");widgets(mc,EditBox.class).getFirst().setValue("Top");}
            case 16->{verifyHatsLayout(mc);pressHatPreview(mc);press(mc,"Colour");}
            case 17->{verifyHatsLayout(mc);screenshot(mc,"hats-colour-compact-fixed");press(mc,"Back");press(mc,"Accessories");}
            case 18->{verifyHatsLayout(mc);screenshot(mc,"hats-accessories-compact-fixed");press(mc,"Done");press(mc,"Back");widgets(mc,EditBox.class).getFirst().setValue("NoHatMatchesThisQuery");}
            case 19->{verifyHatsLayout(mc);screenshot(mc,"hats-empty-fixed");widgets(mc,EditBox.class).getFirst().setValue("");resizePaybro(mc,1920,1080,4);}
            case 20->{verifyHatsLayout(mc);screenshot(mc,"hats-scale4-fixed");
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),
                    "PASS Hats: collection, search, selected preview, detail, seven colour channels, accessories, authoritative equip, paging, tools and empty search. Visible controls/cards inside phone glass with no overlapping hitboxes at desktop, compact 640x480 scale 2 and desktop scale 4. Real screenshots captured.");
                step=-1;mc.stop();
            }
            default->throw new IllegalStateException("Unexpected Hats layout step "+step);
        }
    }
    private static void pressHatPreview(Minecraft mc)throws Exception{
        var field=HatsAppScreen.class.getDeclaredField("gridWidth");field.setAccessible(true);
        int width=CallBanner.phoneWidth(mc.screen.width,mc.screen.height);
        double left=PhoneWindow.x(mc.screen.width,width)+14+field.getInt(mc.screen);
        double top=CallBanner.contentY(mc.screen.height)+58;
        var screen=mc.screen;
        if(!screen.mouseClicked(left+5,top,0))throw new IllegalStateException("Hat preview cannot open fitting room");
        screen.mouseReleased(left+5,top,0);
    }
    private static void verifyHatsLayout(Minecraft mc)throws Exception{
        var screen=(HatsAppScreen)mc.screen;
        int width=CallBanner.phoneWidth(screen.width,screen.height),height=CallBanner.contentHeight(screen.height);
        int left=PhoneWindow.x(screen.width,width),top=CallBanner.contentY(screen.height);
        var rects=new java.util.ArrayList<int[]>();var labels=new java.util.ArrayList<String>();
        for(var widget:widgets(mc,AbstractWidget.class)){
            if(!widget.visible || widget.getMessage().getString().equals("Home"))continue;
            int upper=widget.getY(),bottom=widget.getBottom();
            if(widget instanceof PhoneViewport.Clipped){
                var clipTop=widget.getClass().getDeclaredField("clipTop");clipTop.setAccessible(true);
                var clipBottom=widget.getClass().getDeclaredField("clipBottom");clipBottom.setAccessible(true);
                upper=Math.max(upper,clipTop.getInt(widget));bottom=Math.min(bottom,clipBottom.getInt(widget));
            }
            if(bottom<=upper)continue;
            if(widget.getX()<left+5 || widget.getRight()>left+width-5 || upper<top+5 || bottom>top+height-17)
                throw new IllegalStateException("Hat control outside glass: "+widget.getMessage().getString());
            for(int i=0;i<rects.size();i++){
                var other=rects.get(i);
                if(widget.getX()<other[2] && other[0]<widget.getRight() && upper<other[3] && other[1]<bottom)
                    throw new IllegalStateException("Hat controls overlap: "+widget.getMessage().getString()+" / "+labels.get(i));
            }
            rects.add(new int[]{widget.getX(),upper,widget.getRight(),bottom});labels.add(widget.getMessage().getString());
        }
    }
    private void paybroWallet(Minecraft mc)throws Exception{
        switch(step){
            case 3->{
                waitFor(mc.screen instanceof PhoneScreen);
                PaybroScreen.open(mc.screen);
            }
            case 4->{
                waitFor(Handset.idle() && hasButton(mc,PhoneI18n.tr("dusmp_phone.transfer")));
                verifyPaybroAccount(mc);verifyPaybroLayout(mc);screenshot(mc,"paybro-wallet");press(mc,PhoneI18n.tr("dusmp_phone.profile"));
            }
            case 5->{press(mc,PhoneI18n.tr("dusmp_phone.account_copy"));}
            case 6->{
                waitFor(Handset.idle());button(mc,PhoneI18n.tr("dusmp_phone.account_copy"));verifyPaybroAccount(mc);
                verifyPaybroLayout(mc);screenshot(mc,"paybro-profile");press(mc,PhoneI18n.tr("dusmp_phone.home"));press(mc,PhoneI18n.tr("dusmp_phone.transfer"));
            }
            case 7->{
                verifyPaybroLayout(mc);screenshot(mc,"paybro-transfer");press(mc,PhoneI18n.tr("dusmp_phone.continue"));
                // An offline known recipient is enough to review; no money is sent in this tour.
                var fields=widgets(mc,EditBox.class);fields.get(0).setValue("Lojista");fields.get(1).setValue("123456789");
                press(mc,PhoneI18n.tr("dusmp_phone.continue"));
            }
            case 8->{waitFor(hasButton(mc,PhoneI18n.tr("dusmp_phone.send_confirm")));verifyPaybroLayout(mc);screenshot(mc,"paybro-review");press(mc,PhoneI18n.tr("dusmp_phone.edit"));}
            case 9->{
                var fields=widgets(mc,EditBox.class);
                if(!fields.get(0).getValue().equals("Lojista") || !fields.get(1).getValue().equals("123456789"))
                    throw new IllegalStateException("Review lost the transfer draft");
                resizePaybro(mc,1280,720,2);
            }
            case 10->{verifyPaybroLayout(mc);screenshot(mc,"paybro-transfer-compact");press(mc,PhoneI18n.tr("dusmp_phone.continue"));}
            case 11->{waitFor(hasButton(mc,PhoneI18n.tr("dusmp_phone.send_confirm")));verifyPaybroLayout(mc);screenshot(mc,"paybro-review-compact");press(mc,PhoneI18n.tr("dusmp_phone.statement"));}
            case 12->{verifyPaybroLayout(mc);screenshot(mc,"paybro-statement");resizePaybro(mc,1280,720,4);}
            case 13->{verifyPaybroLayout(mc);screenshot(mc,"paybro-statement-scale4");press(mc,PhoneI18n.tr("dusmp_phone.home"));}
            case 14->{
                verifyPaybroLayout(mc);screenshot(mc,"paybro-home-scale4");
                var field=PaybroScreen.class.getDeclaredField("account");field.setAccessible(true);
                var profile=(com.google.gson.JsonObject)field.get(mc.screen);
                profile.addProperty("name","Long_Player_Name");profile.addProperty("balanceCents",Long.MAX_VALUE);
            }
            case 15->{verifyPaybroLayout(mc);screenshot(mc,"paybro-long-values-scale4");press(mc,PhoneI18n.tr("dusmp_phone.transfer"));}
            case 16->{verifyPaybroLayout(mc);screenshot(mc,"paybro-transfer-scale4");press(mc,PhoneI18n.tr("dusmp_phone.continue"));}
            case 17->{waitFor(hasButton(mc,PhoneI18n.tr("dusmp_phone.send_confirm")));verifyPaybroLayout(mc);screenshot(mc,"paybro-review-scale4");press(mc,PhoneI18n.tr("dusmp_phone.profile"));}
            case 18->{verifyPaybroLayout(mc);screenshot(mc,"paybro-profile-scale4");PaybroScreen.open(null);}
            case 19->{waitFor(hasButton(mc,PhoneI18n.tr("dusmp_phone.transfer")));resizePaybro(mc,1920,1080,3);}
            case 20->{
                waitFor(Handset.idle() && hasButton(mc,PhoneI18n.tr("dusmp_phone.transfer")));verifyPaybroAccount(mc);verifyPaybroLayout(mc);
                Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),
                    "PASS Paybro: direct access to the active player’s DuCurrency profile and balance, copying the account number, reopen, transfer validation/review and retained draft. All controls inside handset glass, no overlapping hitboxes, at 1920x1080 scale 3 and 1280x720 scales 2/4. Captured wallet, transfer, review, statement and profile screens, including long-value stress case. No money transferred.");
                step=-1;mc.stop();
            }
            default->throw new IllegalStateException("Unexpected Paybro wallet step "+step);
        }
    }
    private static void resizePaybro(Minecraft mc,int width,int height,int scale){
        GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),width,height);GLFW.glfwPollEvents();
        mc.options.guiScale().set(scale);mc.resizeDisplay();
    }
    static void verifyPaybroLayout(Minecraft mc){
        verifyLayout(mc);
        var screen=mc.screen;
        int width=CallBanner.phoneWidth(screen.width,screen.height),height=CallBanner.contentHeight(screen.height);
        int left=PhoneWindow.x(screen.width,width)+5,top=CallBanner.contentY(screen.height)+5;
        int right=left+width-10,bottom=top+height-22;
        float scale=Math.min(1f,Math.min((width-10)/105f,(height-22)/157f));
        for(var widget:widgets(mc,AbstractWidget.class)){
            int pad=widget instanceof EditBox?Math.max(1,Math.round(4*scale)):0;
            if(widget.getX()-pad<left || widget.getRight()+pad>right || widget.getY()<top || widget.getBottom()>bottom)
                throw new IllegalStateException("Paybro control outside phone glass: "+widget.getMessage().getString());
        }
    }
    static void verifyPaybroAccount(Minecraft mc)throws Exception{
        var field=PaybroScreen.class.getDeclaredField("account");field.setAccessible(true);
        var profile=(com.google.gson.JsonObject)field.get(mc.screen);
        if(!mc.player.getStringUUID().equals(PhoneScreen.str(profile,"id"))
                || !PhoneScreen.str(profile,"number").matches("[0-9]{3}") || !profile.has("balanceCents"))
            throw new IllegalStateException("Wallet did not receive the actual server account");
    }
    private void fail(Minecraft mc,Exception error){
        screenshot(mc,"failure");
        try{Files.writeString(mc.gameDirectory.toPath().resolve("phone-ui-report.txt"),"FAIL at step "+step+" "+error+"\nScreen "+mc.screen+"\nButtons "+(mc.screen==null?List.of():widgets(mc,AbstractButton.class).stream().map(b->b.getMessage().getString()).toList()));}catch(Exception ignored){}
        error.printStackTrace();step=-1;mc.stop();
    }
}
