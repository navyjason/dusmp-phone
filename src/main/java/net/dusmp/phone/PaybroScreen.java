package net.dusmp.phone;

import static net.dusmp.phone.PhoneI18n.tr;
import static net.dusmp.phone.PhoneI18n.itemName;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/** A wallet inside the handset glass. All layout coordinates use its content area. */
final class PaybroScreen extends Screen implements PhoneWindow.Surface {
    private static final net.minecraft.resources.ResourceLocation COIN=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("ducurrency","textures/gui/coin.png");
    private enum Page { LOGIN, HOME, TRANSFER, REVIEW, STATEMENT, PROFILE, RECEIPT, SHOPS, SHOP_REVIEW }
    private static final int BACKGROUND=0xfff7f8fa,WHITE=0xffffffff,INK=0xff21232a,
            MUTED=0xff6d7078,LINE=0xffe4e6e9,YELLOW=0xffffce32,SOFT=0xfffff1b9,ERROR=0xffa92c35;
    private final Screen parent;
    private Page page=Page.LOGIN;
    private int x,y,w,h;
    private float unit,uiWidth,uiHeight;
    private EditBox recipient,amount,password;
    private String recipientValue="",amountValue="",passwordValue="",status="";
    private JsonObject account=new JsonObject();
    private JsonArray transactions=new JsonArray(),recentTransactions=new JsonArray(),shops=new JsonArray();
    private JsonObject recipientProfile=new JsonObject(),receipt=new JsonObject(),selectedShop=new JsonObject();
    private int historyOffset,shopOffset,quantity=1;
    private boolean historyHasMore,needsPassword;
    private UUID paymentId=UUID.randomUUID();
    private boolean loading;
    private int inFlight;

    private PaybroScreen(Screen parent){super(Component.literal("Paybro"));this.parent=parent;}
    static void open(Screen parent){var screen=new PaybroScreen(parent);Handset.mc.setScreen(screen);screen.requestLoginStatus();}

    @Override protected void init(){
        w=CallBanner.phoneWidth(width,height);h=CallBanner.contentHeight(height);
        x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        // Scale against the glass, including when the player chooses a larger GUI scale.
        unit=Math.min(1f,Math.min((w-10)/105f,(h-22)/157f));
        uiWidth=(w-10)/unit;uiHeight=(h-22)/unit;
        recipient=null;amount=null;password=null;
        action(uiWidth-22,3,19,17,tr("dusmp_phone.close"),"×",false,()->minecraft.setScreen(parent));
        switch(page){
            case LOGIN->loginControls();
            case HOME->homeControls();
            case TRANSFER->transferControls();
            case REVIEW->reviewControls();
            case STATEMENT->statementControls();
            case SHOPS->shopsControls();
            case SHOP_REVIEW->shopReviewControls();
            case RECEIPT->{
                action(6,navTop()-25,uiWidth-12,21,tr("dusmp_phone.statement_open"),true,this::openStatement);
                action(6,navTop()-43,uiWidth-12,14,tr("dusmp_phone.receipt_copy"),false,()->{minecraft.keyboardHandler.setClipboard(receiptText());status=tr("dusmp_phone.copied");});
            }
            case PROFILE->{
                float half=(uiWidth-16)/2;
                action(6,navTop()-26,half,20,tr("dusmp_phone.profile_refresh"),tr("dusmp_phone.refresh"),false,this::requestProfile);
                action(10+half,navTop()-26,half,20,tr("dusmp_phone.account_copy"),tr("dusmp_phone.copy"),false,()->{minecraft.keyboardHandler.setClipboard(PhoneScreen.str(account,"number"));status=tr("dusmp_phone.account_copied");});
                action(uiWidth-43,26,37,14,tr("dusmp_phone.logout"),false,()->request("paybro_logout",new JsonObject(),r->{passwordValue="";show(Page.LOGIN);}));
            }
        }
        if(page!=Page.LOGIN)navigation();
    }
    private void loginControls(){
        password=field(6,84,uiWidth-12,21,tr("dusmp_phone.password"),tr("dusmp_phone.password"),32,passwordValue);
        password.setFormatter((value,offset)->FormattedCharSequence.forward("*".repeat(value.length()),Style.EMPTY));
        password.setResponder(value->passwordValue=value);
        action(6,113,uiWidth-12,22,tr("dusmp_phone.login"),true,this::login);
        setInitialFocus(password);
    }
    private void login(){
        if(loading)return;
        String value=passwordValue.trim();
        if(value.length()<4){status=tr("dusmp_phone.password_short");return;}
        var q=new JsonObject();q.addProperty("password",value);
        request("paybro_login",q,result->{applyProfile(result);passwordValue="";show(Page.HOME);});
    }
    private float cardHeight(){return Math.clamp(44+(uiHeight-157)/3,44,68);}
    private float sendTop(){return 39+cardHeight()+6;}
    private float navTop(){return uiHeight-23;}
    private void homeControls(){
        float half=(uiWidth-16)/2;
        action(6,sendTop(),half,21,tr("dusmp_phone.transfer"),true,()->show(Page.TRANSFER));
        action(10+half,sendTop(),half,21,tr("dusmp_phone.shops"),false,this::openShops);
    }
    private void transferControls(){
        recipient=field(6,53,uiWidth-12,19,tr("dusmp_phone.recipient"),tr("dusmp_phone.recipient_hint"),128,recipientValue);
        recipient.setResponder(value->recipientValue=value);
        amount=field(6,88,uiWidth-12,19,tr("dusmp_phone.amount"),"0",9,amountValue);
        amount.setFilter(value->value.matches("[0-9]{0,9}"));amount.setResponder(value->amountValue=value);
        action(6,navTop()-25,uiWidth-12,21,tr("dusmp_phone.continue"),true,this::reviewTransfer);
    }
    private void reviewTransfer(){
        if(loading)return;
        if(recipientValue.isBlank()){status=tr("dusmp_phone.recipient_required");return;}
        if(amountValue.isBlank() || Long.parseLong(amountValue)==0){status=tr("dusmp_phone.amount_positive");return;}
        String query=recipientValue.strip(),reviewedAmount=amountValue;
        var q=new JsonObject();q.addProperty("recipientNumber",query);
        request("paybro_resolve",q,result->{
            if(page!=Page.TRANSFER)return;
            status="";
            if(!query.equals(recipientValue.strip()) || !reviewedAmount.equals(amountValue))return;
            recipientProfile=result;paymentId=UUID.randomUUID();show(Page.REVIEW);
        });
    }
    private void reviewControls(){
        action(6,navTop()-25,uiWidth-12,21,tr("dusmp_phone.send_confirm"),true,this::submitTransfer);
        action(6,navTop()-43,uiWidth-12,14,tr("dusmp_phone.edit"),false,()->show(Page.TRANSFER));
    }
    private void navigation(){
        Page[] pages={Page.HOME,Page.STATEMENT,Page.PROFILE};
        String[] names={tr("dusmp_phone.home"),tr("dusmp_phone.statement"),tr("dusmp_phone.profile_id")},captions={tr("dusmp_phone.home"),tr("dusmp_phone.statement"),tr("dusmp_phone.profile")};
        float cell=uiWidth/3;
        for(int i=0;i<pages.length;i++){
            Page target=pages[i];
            Runnable go=target==Page.STATEMENT?this::openStatement:()->{show(target);requestProfile();};
            var button=new WalletButton(px(i*cell),py(navTop()),px((i+1)*cell)-px(i*cell),size(23),names[i],captions[i],false,go);
            button.tab=i;button.selected=page==target;addRenderableWidget(button);
        }
    }
    private void action(float left,float top,float width,float height,String label,boolean primary,Runnable run){
        action(left,top,width,height,label,label,primary,run);
    }
    private void action(float left,float top,float width,float height,String label,String caption,boolean primary,Runnable run){
        addRenderableWidget(new WalletButton(px(left),py(top),size(width),size(height),label,caption,primary,run));
    }
    private EditBox field(float left,float top,float width,float height,String label,String hint,int max,String value){
        var field=new WalletField(px(left+4),py(top),size(width-8),size(height),label);
        field.setMaxLength(max);field.setValue(value);field.setHint(Component.literal(hint));
        return addRenderableWidget(field);
    }
    private void requestProfile(){
        request("paybro_profile",new JsonObject(),result->{
            applyProfile(result);status="";rebuildWidgets();
        });
    }
    private void requestLoginStatus(){request("paybro_status",new JsonObject(),result->{needsPassword=result.has("needsPassword") && result.get("needsPassword").getAsBoolean();status="";});}
    private void applyProfile(JsonObject result){account=result;if(result.has("transactions")){transactions=result.getAsJsonArray("transactions");recentTransactions=transactions;}}
    private void submitTransfer(){
        var q=new JsonObject();
        q.addProperty("recipientNumber",PhoneScreen.str(recipientProfile,"number"));
        q.addProperty("recipientId",PhoneScreen.str(recipientProfile,"recipientId"));
        q.addProperty("amount",amountValue);
        q.addProperty("paymentId",paymentId.toString());
        request("paybro_transfer",q,result->{
            if(result.has("success") && result.get("success").getAsBoolean()){
                applyProfile(result);recipientValue="";amountValue="";showReceipt(paymentId.toString());
            }
        });
    }
    private void request(String action,JsonObject q,java.util.function.Consumer<JsonObject> done){
        if(loading && (action.equals("paybro_transfer") || action.equals("paybro_shop_buy") || action.equals("paybro_login")))return;
        inFlight++;loading=true;status=page==Page.LOGIN?tr("dusmp_phone.logging_in"):tr("dusmp_phone.loading");
        Handset.request(action,q,result->{
            inFlight--;loading=inFlight>0;
            if(result.has("error")){
                if(result.has("loginRequired")){passwordValue="";show(Page.LOGIN);}
                status=message(PhoneScreen.str(result,"error"));return;
            }
            done.accept(result);
        });
    }
    private String message(String error){
        return switch(error){
            case "Insufficient balance"->tr("dusmp_phone.error.insufficient_balance");
            case "You cannot transfer to yourself"->tr("dusmp_phone.error.recipient_self");
            case "Recipient phone number not found"->tr("dusmp_phone.error.number_missing");
            case "DuCurrency is not installed on this server"->tr("dusmp_phone.error.bank_unavailable");
            case "Phone network unavailable here","Phone network is offline"->tr("dusmp_phone.error.offline");
            case "Phone request timed out"->tr("dusmp_phone.error.timeout");
            default->PhoneI18n.error(error);
        };
    }
    private void show(Page next){page=next;status="";rebuildWidgets();}
    private void showReceipt(String id){
        receipt=new JsonObject();for(var row:transactions)if(PhoneScreen.str(row.getAsJsonObject(),"id").equals(id)){receipt=row.getAsJsonObject();break;}
        show(Page.RECEIPT);
    }
    private void openStatement(){historyOffset=0;show(Page.STATEMENT);loadHistory();}
    private void loadHistory(){
        var q=new JsonObject();q.addProperty("offset",historyOffset);
        request("paybro_history",q,r->{transactions=r.getAsJsonArray("transactions");historyHasMore=r.get("hasMore").getAsBoolean();status="";rebuildWidgets();});
    }
    private void statementControls(){
        for(int i=0;i<Math.min(3,transactions.size());i++){
            var row=transactions.get(i).getAsJsonObject();
            addRenderableWidget(new TransactionRow(px(6),py(43+i*23),size(uiWidth-12),size(21),row));
        }
        action(6,navTop()-20,18,15,tr("dusmp_phone.previous"),"‹",false,()->{if(historyOffset>=3){historyOffset-=3;loadHistory();}});
        action(27,navTop()-20,uiWidth-54,15,tr("dusmp_phone.statement_refresh"),tr("dusmp_phone.refresh"),false,this::loadHistory);
        action(uiWidth-24,navTop()-20,18,15,tr("dusmp_phone.next"),"›",false,()->{if(historyHasMore){historyOffset+=3;loadHistory();}});
    }
    private void openShops(){shopOffset=0;show(Page.SHOPS);loadShops();}
    private void loadShops(){request("paybro_shops",new JsonObject(),r->{shops=r.getAsJsonArray("shops");shopOffset=Math.min(shopOffset,Math.max(0,shops.size()-1));status="";rebuildWidgets();});}
    private void shopsControls(){
        for(int i=0;i<2 && shopOffset+i<shops.size();i++){
            var row=shops.get(shopOffset+i).getAsJsonObject();
            var button=new WalletButton(px(6),py(43+i*30),size(uiWidth-12),size(27),tr("dusmp_phone.buy_item",itemName(row)),itemName(row),false,()->{selectedShop=row;quantity=1;paymentId=UUID.randomUUID();show(Page.SHOP_REVIEW);});
            button.shop=row;addRenderableWidget(button);
            button.active=row.get("stock").getAsInt()>0;
        }
        action(6,navTop()-20,18,15,tr("dusmp_phone.shop_previous"),"‹",false,()->{shopOffset=Math.max(0,shopOffset-2);rebuildWidgets();});
        action(27,navTop()-20,uiWidth-54,15,tr("dusmp_phone.shops_refresh"),tr("dusmp_phone.refresh"),false,this::loadShops);
        action(uiWidth-24,navTop()-20,18,15,tr("dusmp_phone.shop_next"),"›",false,()->{if(shopOffset+2<shops.size()){shopOffset+=2;rebuildWidgets();}});
    }
    private void shopReviewControls(){
        action(6,navTop()-45,24,16,tr("dusmp_phone.decrease"),"−",false,()->quantity=Math.max(1,quantity-1));
        action(uiWidth-30,navTop()-45,24,16,tr("dusmp_phone.increase"),"+",false,()->quantity=Math.max(1,Math.min(Math.min(64,selectedShop.get("stock").getAsInt()),quantity+1)));
        action(6,navTop()-25,uiWidth-12,21,tr("dusmp_phone.pay"),true,this::buyShop);
    }
    private void buyShop(){
        var q=new JsonObject();for(String key:new String[]{"x","y","z","dimension","priceCents"})q.add(key,selectedShop.get(key));
        q.addProperty("count",quantity);q.addProperty("paymentId",paymentId.toString());
        request("paybro_shop_buy",q,r->{if(r.has("success") && r.get("success").getAsBoolean()){applyProfile(r);showReceipt(paymentId.toString());}});
    }
    private long cents(){return account.has("balanceCents")?account.get("balanceCents").getAsLong():0L;}
    private String money(long value){return PhoneI18n.money(value);}
    private int px(float left){return x+5+Math.round(left*unit);}
    private int py(float top){return y+5+Math.round(top*unit);}
    private int size(float value){return Math.max(1,Math.round(value*unit));}
    private void box(GuiGraphics g,float left,float top,float width,float height,int color){
        DuOsTheme.cut(g,px(left),py(top),size(width),size(height),size(3),color);
    }
    /** Fits complete labels; long values are wrapped separately instead of chopped mid-word. */
    private void text(GuiGraphics g,String value,float left,float top,float width,float scale,int color){
        textAt(g,value,px(left),py(top),size(width),unit*scale,color);
    }
    private void textAt(GuiGraphics g,String value,float left,float top,int width,float scale,int color){
        float fit=Math.min(scale,(float)Math.max(1,width)/Math.max(1,font.width(value)));
        g.pose().pushPose();g.pose().translate(left,top,0);g.pose().scale(fit,fit,1);
        g.drawString(font,value,0,0,color,false);g.pose().popPose();
    }
    private void centered(GuiGraphics g,String value,float top,float scale,int color){
        float fit=Math.min(scale,(uiWidth-12)/Math.max(1,font.width(value)));
        text(g,value,(uiWidth-font.width(value)*fit)/2,top,uiWidth-12,fit,color);
    }
    private void paragraph(GuiGraphics g,String value,float left,float top,float width,float available,float scale,int color){
        var lines=font.split(Component.literal(value),Math.max(1,(int)(width/scale)));
        float fit=Math.min(scale,Math.max(8,available)/Math.max(1,lines.size()*(font.lineHeight+2)));
        for(int i=0;i<lines.size();i++){
            g.pose().pushPose();g.pose().translate(px(left),py(top+i*(font.lineHeight+2)*fit),0);g.pose().scale(unit*fit,unit*fit,1);
            g.drawString(font,lines.get(i),0,0,color,false);g.pose().popPose();
        }
    }
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        DuOsTheme.handset(g,x,y,w,h);
        // The clip is a final safeguard; controls are also laid out strictly inside the glass.
        g.enableScissor(x+5,y+5,x+w-5,y+h-17);
        try{
            g.fill(x+5,y+5,x+w-5,y+h-17,BACKGROUND);
            box(g,6,4,14,14,YELLOW);text(g,"P",10,6,8,1.1f,INK);
            text(g,"Paybro",24,7,uiWidth-50,.95f,INK);
            if(page==Page.LOGIN)renderLogin(g);
            else{
                switch(page){
                    case HOME->renderHome(g);
                    case TRANSFER->renderTransfer(g);
                    case REVIEW->renderReview(g);
                    case STATEMENT->renderStatement(g);
                    case PROFILE->renderProfile(g);
                    case SHOPS->renderShops(g);
                    case SHOP_REVIEW->renderShopReview(g);
                    case RECEIPT->renderReceipt(g);
                    default->{}
                }
                g.fill(px(0),py(navTop()),px(uiWidth),py(uiHeight),WHITE);
                g.fill(px(0),py(navTop()),px(uiWidth),py(navTop())+1,LINE);
            }
            super.render(g,mx,my,dt);
        }finally{g.disableScissor();}
    }
    private void renderLogin(GuiGraphics g){
        box(g,uiWidth/2-12,29,24,24,YELLOW);text(g,"P",uiWidth/2-6,32,14,1.7f,INK);
        centered(g,tr("dusmp_phone.welcome"),60,1.0f,INK);
        text(g,needsPassword?tr("dusmp_phone.password_create"):tr("dusmp_phone.paybro_password"),6,74,uiWidth-12,.7f,MUTED);
        if(!status.isBlank())paragraph(g,status,6,140,uiWidth-12,uiHeight-144,.68f,loading?MUTED:ERROR);
    }
    private void renderHome(GuiGraphics g){
        text(g,tr("dusmp_phone.greeting",PhoneScreen.str(account,"name")),6,27,uiWidth-12,.8f,INK);
        box(g,6,39,uiWidth-12,cardHeight(),YELLOW);
        g.blit(COIN,px(12),py(44),size(10),size(10),0,0,16,16,16,16);
        text(g,tr("dusmp_phone.balance_available"),26,46,uiWidth-38,.68f,INK);
        text(g,money(cents()),12,60,uiWidth-24,1.35f,INK);
        float activity=sendTop()+28;
        text(g,tr("dusmp_phone.activity"),6,activity,uiWidth-12,.75f,INK);
        if(!status.isBlank())paragraph(g,status,6,activity+11,uiWidth-12,navTop()-activity-14,.66f,INK);
        else if(recentTransactions.isEmpty())text(g,tr("dusmp_phone.activity_empty"),6,activity+12,uiWidth-12,.64f,MUTED);
        else{
            var recent=recentTransactions.get(0).getAsJsonObject();
            text(g,PhoneScreen.str(recent,"counterparty"),6,activity+12,(uiWidth-18)/2,.65f,INK);
            text(g,(recent.get("outgoing").getAsBoolean()?"−":"+")+money(recent.get("amountCents").getAsLong()),uiWidth/2,activity+12,uiWidth/2-6,.65f,INK);
        }
    }
    private void renderTransfer(GuiGraphics g){
        if(status.isBlank())text(g,tr("dusmp_phone.send_money"),6,27,uiWidth-12,.95f,INK);
        else paragraph(g,status,6,25,uiWidth-12,17,.66f,ERROR);
        text(g,tr("dusmp_phone.who"),6,43,uiWidth-12,.7f,MUTED);
        text(g,tr("dusmp_phone.amount_du"),6,78,uiWidth-12,.7f,MUTED);
    }
    private void renderReview(GuiGraphics g){
        if(status.isBlank())text(g,tr("dusmp_phone.send_review"),6,27,uiWidth-12,.95f,INK);
        else paragraph(g,status,6,25,uiWidth-12,17,.66f,ERROR);
        box(g,6,43,uiWidth-12,45,WHITE);
        text(g,PhoneScreen.str(recipientProfile,"name"),12,48,uiWidth-24,.85f,INK);
        text(g,"#"+PhoneScreen.str(recipientProfile,"number"),12,59,uiWidth-24,.7f,MUTED);
        text(g,money(Long.parseLong(amountValue)*100),12,71,uiWidth-24,1.2f,INK);
    }
    private void renderStatement(GuiGraphics g){
        text(g,tr("dusmp_phone.statement"),6,27,uiWidth-12,1.05f,INK);
        text(g,tr("dusmp_phone.balance",money(cents())),6,36,uiWidth-12,.62f,MUTED);
        if(transactions.isEmpty())paragraph(g,status.isBlank()?tr("dusmp_phone.statement_empty"):status,6,57,uiWidth-12,25,.76f,MUTED);
    }
    private void renderProfile(GuiGraphics g){
        if(status.isBlank())text(g,tr("dusmp_phone.your_profile"),6,28,uiWidth-55,.9f,INK);
        else paragraph(g,status,6,25,uiWidth-55,17,.6f,MUTED);
        box(g,6,45,uiWidth-12,58,WHITE);
        text(g,PhoneScreen.str(account,"name"),12,52,uiWidth-24,1.05f,INK);
        text(g,tr("dusmp_phone.your_account"),12,68,uiWidth-24,.65f,MUTED);
        text(g,PhoneScreen.str(account,"number"),12,78,uiWidth-24,1.05f,INK);
        String nationality=PhoneScreen.str(account,"nationality");
        if(!nationality.isBlank())text(g,nationality,12,93,uiWidth-24,.65f,MUTED);
    }
    private void renderShops(GuiGraphics g){
        text(g,tr("dusmp_phone.shops_nearby"),6,27,uiWidth-12,.95f,INK);
        if(shops.isEmpty())paragraph(g,status.isBlank()?tr("dusmp_phone.shops_empty"):status,6,53,uiWidth-12,42,.76f,MUTED);
    }
    private void renderShopReview(GuiGraphics g){
        if(status.isBlank())text(g,tr("dusmp_phone.purchase_review"),6,27,uiWidth-12,.95f,INK);
        else paragraph(g,status,6,25,uiWidth-12,17,.66f,ERROR);
        box(g,6,43,uiWidth-12,42,WHITE);
        text(g,itemName(selectedShop),12,49,uiWidth-24,.85f,INK);
        text(g,PhoneScreen.str(selectedShop,"ownerName"),12,61,uiWidth-24,.65f,MUTED);
        String total;try{total=money(Math.multiplyExact(selectedShop.get("priceCents").getAsLong(),quantity));}catch(ArithmeticException error){total=tr("dusmp_phone.amount_large");}
        text(g,total,12,73,uiWidth-24,.95f,INK);
        text(g,Integer.toString(quantity),uiWidth/2-8,navTop()-41,16,.85f,INK);
    }
    private static String when(JsonObject row){
        return row.has("timestamp")?DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT).withLocale(PhoneI18n.locale()).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(row.get("timestamp").getAsLong())):"";
    }
    private String receiptText(){
        if(receipt.isEmpty())return tr("dusmp_phone.payment_done");
        return tr("dusmp_phone.receipt_text",PhoneScreen.str(receipt,"id"),when(receipt),money(receipt.get("amountCents").getAsLong()),PhoneScreen.str(receipt,"counterparty"),tr(PhoneScreen.str(receipt,"kind").equals("commerce")?"dusmp_phone.purchase":"dusmp_phone.sent"));
    }
    private void renderReceipt(GuiGraphics g){
        text(g,status.equals(tr("dusmp_phone.copied"))?status:tr("dusmp_phone.receipt"),6,27,uiWidth-12,.95f,INK);
        box(g,6,43,uiWidth-12,42,WHITE);
        if(receipt.isEmpty()){paragraph(g,tr("dusmp_phone.payment_done_details"),12,50,uiWidth-24,30,.75f,INK);return;}
        text(g,money(receipt.get("amountCents").getAsLong()),12,49,uiWidth-24,1.1f,INK);
        text(g,PhoneScreen.str(receipt,"counterparty"),12,63,uiWidth-24,.8f,INK);
        text(g,when(receipt),12,75,uiWidth-24,.65f,MUTED);
    }
    private final class TransactionRow extends Button{
        private final JsonObject row;
        TransactionRow(int left,int top,int width,int height,JsonObject row){
            super(left,top,width,height,Component.literal(tr("dusmp_phone.transaction_row",PhoneScreen.str(row,"id"))),button->{receipt=row;show(Page.RECEIPT);},DEFAULT_NARRATION);this.row=row;
        }
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float dt){
            DuOsTheme.cut(g,getX(),getY(),getWidth(),getHeight(),size(3),isHoveredOrFocused()?SOFT:WHITE);
            int half=getWidth()/2;
            textAt(g,PhoneScreen.str(row,"counterparty"),getX()+size(4),getY()+size(3),half-size(7),.72f*unit,INK);
            boolean outgoing=row.get("outgoing").getAsBoolean();
            textAt(g,(outgoing?"−":"+")+money(row.get("amountCents").getAsLong()),getX()+half,getY()+size(3),half-size(4),.72f*unit,outgoing?INK:0xff227b48);
            String kind=PhoneScreen.str(row,"kind").equals("commerce")?tr("dusmp_phone.purchase"):outgoing?tr("dusmp_phone.sent"):tr("dusmp_phone.received");
            textAt(g,kind+" · "+when(row),getX()+size(4),getY()+size(13),getWidth()-size(8),.58f*unit,MUTED);
        }
    }
    private final class WalletField extends EditBox{
        WalletField(int left,int top,int width,int height,String label){
            super(PaybroScreen.this.font,left,top,width,height,Component.literal(label));
            setBordered(false);setTextColor(INK);setTextColorUneditable(MUTED);setTextShadow(false);
        }
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float dt){
            int pad=size(4);
            DuOsTheme.cut(g,getX()-pad,getY(),getWidth()+pad*2,getHeight(),size(3),isFocused()?INK:LINE);
            DuOsTheme.cut(g,getX()-pad+1,getY()+1,getWidth()+pad*2-2,getHeight()-2,size(2),WHITE);
            g.enableScissor(getX(),getY()+1,getRight(),getBottom()-1);
            g.pose().pushPose();
            try{
                g.pose().translate(0,Math.max(0,(getHeight()-PaybroScreen.this.font.lineHeight)/2),0);
                super.renderWidget(g,mx,my,dt);
            }finally{g.pose().popPose();g.disableScissor();}
        }
        @Override protected net.minecraft.network.chat.MutableComponent createNarrationMessage(){
            return page==Page.LOGIN?Component.literal(tr("dusmp_phone.paybro_password")):super.createNarrationMessage();
        }
    }
    private final class WalletButton extends Button{
        private final String caption;
        private final boolean primary;
        private int tab=-1;
        private boolean selected;
        private JsonObject shop;
        WalletButton(int left,int top,int width,int height,String label,String caption,boolean primary,Runnable run){
            super(left,top,width,height,Component.literal(label),button->run.run(),DEFAULT_NARRATION);
            this.caption=caption;this.primary=primary;
        }
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float dt){
            int left=getX(),top=getY(),wide=getWidth(),high=getHeight();
            if(shop!=null){
                DuOsTheme.cut(g,left,top,wide,high,size(3),isHoveredOrFocused()?SOFT:WHITE);
                textAt(g,itemName(shop),left+size(5),top+size(2),wide-size(10),.78f*unit,active?INK:MUTED);
                textAt(g,PhoneScreen.str(shop,"ownerName"),left+size(5),top+size(11),wide-size(10),.65f*unit,INK);
                textAt(g,money(shop.get("priceCents").getAsLong())+" · "+tr("dusmp_phone.units",shop.get("stock").getAsInt()),left+size(5),top+size(19),wide-size(10),.65f*unit,MUTED);
                return;
            }
            if(tab>=0){
                int center=left+wide/2,iconTop=top+size(4),ink=selected?INK:MUTED;
                if(selected)DuOsTheme.cut(g,center-size(10),top+size(2),size(20),size(12),size(5),SOFT);
                if(tab==0){
                    g.renderOutline(center-size(4),iconTop+size(2),size(8),size(6),ink);
                    g.fill(center-size(3),iconTop,center+size(3),iconTop+size(2),ink);
                }else if(tab==1){
                    for(int i=0;i<3;i++)g.fill(center-size(4),iconTop+size(i*3),center+size(4),iconTop+size(i*3)+1,ink);
                }else{
                    DuOsTheme.cut(g,center-size(2),iconTop,size(4),size(4),1,ink);
                    DuOsTheme.cut(g,center-size(4),iconTop+size(5),size(8),size(4),1,ink);
                }
                float scale=Math.min(.62f*unit,(wide-size(4))/(float)Math.max(1,font.width(caption)));
                textAt(g,caption,center-font.width(caption)*scale/2,top+size(15),wide-size(4),scale,ink);
                return;
            }
            int fill=primary?YELLOW:WHITE;
            if(isHoveredOrFocused())fill=primary?0xffffdf70:SOFT;
            DuOsTheme.cut(g,left,top,wide,high,Math.min(size(6),high/2),fill);
            float scale=Math.min(.82f*unit,(wide-size(10))/(float)Math.max(1,font.width(caption)));
            textAt(g,caption,left+(wide-font.width(caption)*scale)/2,top+(high-font.lineHeight*scale)/2,wide-size(8),scale,INK);
        }
    }
    @Override public void shiftPhone(int dx,int dy){x+=dx;y+=dy;}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override public void onClose(){if(page==Page.TRANSFER || page==Page.REVIEW)show(Page.HOME);else minecraft.setScreen(parent);}
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){onClose();return true;}
        if(page==Page.LOGIN && (key==org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key==org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER)){login();return true;}
        return super.keyPressed(key,scan,mods);
    }
}
