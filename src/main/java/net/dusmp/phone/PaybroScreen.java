package net.dusmp.phone;

import static net.dusmp.phone.DuOsTheme.*;
import static net.dusmp.phone.PhoneI18n.tr;
import static net.dusmp.phone.PhoneI18n.itemName;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** A wallet inside the handset glass. All layout coordinates use its content area. */
final class PaybroScreen extends Screen implements PhoneWindow.Surface {
    private static final ResourceLocation COIN=ResourceLocation.fromNamespaceAndPath("ducurrency","textures/gui/coin.png");
    private enum Page { OPENING, HOME, TRANSFER, REVIEW, STATEMENT, PROFILE, RECEIPT, SHOPS, SHOP_REVIEW }
    private static final int CARD_GOLD=0xffffd15a,CARD_INK=0xff352915;
    private static final ItemStack SHOP_ICON=Items.CHEST.getDefaultInstance(),STATEMENT_ICON=Items.PAPER.getDefaultInstance();
    private enum Glyph { WALLET, STATEMENT, PROFILE, SEND, SHOP, EDIT, CONFIRM, COPY, PREVIOUS, NEXT, PLUS, MINUS, RETRY }
    private final PhoneScroll shopScroll=new PhoneScroll();
    private PhoneViewport<ShopRow> shopList;
    private final Screen parent;
    private Page page=Page.OPENING;
    private int x,y,w,h;
    private float unit,uiWidth,uiHeight;
    private EditBox recipient,amount;
    private String recipientValue="",amountValue="",status="";
    private JsonObject account=new JsonObject();
    private JsonArray transactions=new JsonArray(),recentTransactions=new JsonArray(),shops=new JsonArray();
    private JsonObject recipientProfile=new JsonObject(),receipt=new JsonObject(),selectedShop=new JsonObject();
    private int historyOffset,quantity=1;
    private boolean historyHasMore;
    private UUID paymentId=UUID.randomUUID();
    private boolean loading;
    private int inFlight;

    private PaybroScreen(Screen parent){super(Component.literal("Paybro"));this.parent=parent;}
    static void open(Screen parent){var screen=new PaybroScreen(parent);Handset.mc.setScreen(screen);screen.requestProfile();}

    @Override protected void init(){
        w=CallBanner.phoneWidth(width,height);h=CallBanner.contentHeight(height);
        x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        // Scale against the glass, including when the player chooses a larger GUI scale.
        unit=Math.min(1f,Math.min((w-10)/105f,(h-22)/157f));
        uiWidth=(w-10)/unit;uiHeight=(h-22)/unit;
        recipient=null;amount=null;shopList=null;
        var back=new DuOsButton(x+8,y+8,19,17,tr("gui.back"),DuOsButton.Style.BACK,this::onClose);
        back.setMessage(Component.translatable("gui.back"));
        back.setTooltip(Tooltip.create(back.getMessage()));
        addRenderableWidget(back);
        switch(page){
            case OPENING->{
                if(!loading && !status.isEmpty())
                    action(6,95,uiWidth-12,21,tr("dusmp_phone.retry"),Glyph.RETRY,true,this::requestProfile);
            }
            case HOME->homeControls();
            case TRANSFER->transferControls();
            case REVIEW->reviewControls();
            case STATEMENT->statementControls();
            case SHOPS->shopsControls();
            case SHOP_REVIEW->shopReviewControls();
            case RECEIPT->{
                action(6,navTop()-25,uiWidth-12,21,tr("dusmp_phone.statement_open"),Glyph.STATEMENT,true,this::openStatement);
                action(6,navTop()-43,uiWidth-12,14,tr("dusmp_phone.receipt_copy"),Glyph.COPY,false,()->{minecraft.keyboardHandler.setClipboard(receiptText());status=tr("dusmp_phone.copied");});
            }
            case PROFILE->{
                action(6,navTop()-26,uiWidth-12,20,tr("dusmp_phone.account_copy"),Glyph.COPY,false,()->{minecraft.keyboardHandler.setClipboard(PhoneScreen.str(account,"number"));status=tr("dusmp_phone.account_copied");});
            }
        }
        if(page!=Page.OPENING)navigation();
    }
    private float cardHeight(){return Math.clamp(44+(uiHeight-157)/3,44,68);}
    private float sendTop(){return 39+cardHeight()+6;}
    private float navTop(){return uiHeight-23;}
    private void homeControls(){
        float half=(uiWidth-16)/2;
        action(6,sendTop(),half,21,tr("dusmp_phone.transfer"),Glyph.SEND,true,()->show(Page.TRANSFER));
        action(10+half,sendTop(),half,21,tr("dusmp_phone.shops"),Glyph.SHOP,false,()->openShops(true));
    }
    private void transferControls(){
        recipient=field(6,53,uiWidth-12,19,tr("dusmp_phone.recipient"),tr("dusmp_phone.recipient_hint"),128,recipientValue);
        recipient.setResponder(value->recipientValue=value);
        amount=field(6,88,uiWidth-12,19,tr("dusmp_phone.amount"),"0",9,amountValue);
        amount.setFilter(value->value.matches("[0-9]{0,9}"));amount.setResponder(value->amountValue=value);
        action(6,navTop()-25,uiWidth-12,21,tr("dusmp_phone.continue"),Glyph.NEXT,true,this::reviewTransfer);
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
        action(6,navTop()-25,uiWidth-12,21,tr("dusmp_phone.send_confirm"),Glyph.CONFIRM,true,this::submitTransfer);
        action(6,navTop()-43,uiWidth-12,14,tr("dusmp_phone.edit"),Glyph.EDIT,false,()->show(Page.TRANSFER));
    }
    private void navigation(){
        Page[] pages={Page.HOME,Page.STATEMENT,Page.PROFILE};
        String[] names={tr("dusmp_phone.home"),tr("dusmp_phone.statement"),tr("dusmp_phone.profile_id")};
        Glyph[] icons={Glyph.WALLET,Glyph.STATEMENT,Glyph.PROFILE};
        float cell=uiWidth/3;
        for(int i=0;i<pages.length;i++){
            Page target=pages[i];
            Runnable go=target==Page.STATEMENT?this::openStatement:()->{show(target);requestProfile();};
            var button=new WalletButton(px(i*cell),py(navTop()),px((i+1)*cell)-px(i*cell),size(23),names[i],icons[i],false,true,go);
            button.selected=page==target;
            addRenderableWidget(button);
        }
    }
    private void action(float left,float top,float width,float height,String label,Glyph icon,boolean primary,Runnable run){
        addRenderableWidget(new WalletButton(px(left),py(top),size(width),size(height),label,icon,primary,width<=24,run));
    }
    private EditBox field(float left,float top,float width,float height,String label,String hint,int max,String value){
        var field=new WalletField(px(left+4),py(top),size(width-8),size(height),label);
        field.setMaxLength(max);field.setValue(value);field.setHint(Component.literal(hint));
        return addRenderableWidget(field);
    }
    private void requestProfile(){
        request("paybro_profile",new JsonObject(),result->{
            applyProfile(result);
            if(page==Page.OPENING)page=Page.HOME;
            status="";rebuildWidgets();
        });
    }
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
        if(loading && (action.equals("paybro_transfer") || action.equals("paybro_shop_buy")))return;
        inFlight++;loading=true;status=tr("dusmp_phone.loading");
        if(page==Page.OPENING)rebuildWidgets();
        Handset.request(action,q,result->{
            inFlight--;loading=inFlight>0;
            if(result.has("error")){
                status=message(PhoneScreen.str(result,"error"));
                if(page==Page.OPENING)rebuildWidgets();
                return;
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
        action(6,navTop()-20,18,15,tr("dusmp_phone.previous"),Glyph.PREVIOUS,false,()->{if(historyOffset>=3){historyOffset-=3;loadHistory();}});
        action(uiWidth-24,navTop()-20,18,15,tr("dusmp_phone.next"),Glyph.NEXT,false,()->{if(historyHasMore){historyOffset+=3;loadHistory();}});
    }
    private void openShops(boolean fromHome){
        if(fromHome){
            shopScroll.reset();
            shops=new JsonArray();
        }
        show(Page.SHOPS);
        request("paybro_shops",new JsonObject(),result->{
            shops=result.getAsJsonArray("shops");status="";rebuildWidgets();
        });
    }
    private void shopsControls(){
        int top=py(42),high=py(navTop()-3)-top;
        int pitch=size(30),rowHeight=size(27);
        int available=size(uiWidth-12);
        int rowWidth=shops.size()*pitch>high?available-size(4):available;
        PhoneViewport.Cell[] cells=new PhoneViewport.Cell[shops.size()];
        for(int i=0;i<cells.length;i++)cells[i]=new PhoneViewport.Cell(0,i*pitch,rowHeight);
        shopList=new PhoneViewport<>(shopScroll,px(6),top,available,high,false,cells,
                i->new ShopRow(rowWidth,rowHeight,shops.get(i).getAsJsonObject()),this::addWidget,this::removeWidget);
        shopList.position(System.nanoTime());
        addRenderableOnly(shopList);
    }
    private void shopReviewControls(){
        action(6,navTop()-45,24,16,tr("dusmp_phone.decrease"),Glyph.MINUS,false,()->quantity=Math.max(1,quantity-1));
        action(uiWidth-30,navTop()-45,24,16,tr("dusmp_phone.increase"),Glyph.PLUS,false,()->quantity=Math.max(1,Math.min(Math.min(64,selectedShop.get("stock").getAsInt()),quantity+1)));
        action(6,navTop()-25,uiWidth-12,21,tr("dusmp_phone.pay"),Glyph.CONFIRM,true,this::buyShop);
    }
    private void buyShop(){
        var q=new JsonObject();for(String key:new String[]{"x","y","z","dimension","priceCents"})q.add(key,selectedShop.get(key));
        q.addProperty("count",quantity);q.addProperty("paymentId",paymentId.toString());
        request("paybro_shop_buy",q,r->{if(r.has("success") && r.get("success").getAsBoolean()){applyProfile(r);showReceipt(paymentId.toString());}});
    }
    private long cents(){return account.get("balanceCents").getAsLong();}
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
            DuOsTheme.title(g,x,y,w,AppTile.App.PAYBRO.title(),AppTile.App.PAYBRO,0);
            if(page==Page.OPENING){
                paragraph(g,status,6,62,uiWidth-12,28,.8f,loading?MUTED:AMBER);
            }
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
                g.fill(px(0),py(navTop()),px(uiWidth),py(uiHeight),SURFACE);
                g.fill(px(0),py(navTop()),px(uiWidth),py(navTop())+1,LINE);
            }
            super.render(g,mx,my,dt);
            if(shopList!=null)drawShopScrollBar(g);
        }finally{g.disableScissor();}
    }
    private void renderHome(GuiGraphics g){
        text(g,tr("dusmp_phone.greeting",PhoneScreen.str(account,"name")),6,27,uiWidth-12,.8f,PAPER);
        float top=39,cardWidth=uiWidth-12,card=cardHeight();
        int gold=DuOsTheme.mix(CARD_GOLD,DuOsTheme.accent(),12);
        box(g,6,top,cardWidth,card,DuOsTheme.mix(gold,CARD_INK,40));
        box(g,7,top+1,cardWidth-2,card-3,gold);
        g.fill(px(10),py(top+2),px(uiWidth-10),py(top+2)+1,DuOsTheme.mix(gold,0xffffffff,50));
        g.blit(COIN,px(11),py(top+4),size(8),size(8),0,0,16,16,16,16);
        text(g,tr("dusmp_phone.balance_available"),22,top+5,uiWidth-34,.65f,CARD_INK);
        String balance=money(cents());
        int cardPixels=size(cardWidth-12);
        float scale=Math.min(Math.min(unit*2.35f,cardPixels/(float)font.width(balance)),size(card*.46f)/(float)font.lineHeight);
        float midX=(px(6)+px(uiWidth-6))/2f,midY=(py(top)+py(top+card))/2f;
        textAt(g,balance,midX-font.width(balance)*scale/2,midY-font.lineHeight*scale/2,cardPixels,scale,CARD_INK);
        float activity=sendTop()+28;
        text(g,tr("dusmp_phone.activity"),6,activity,uiWidth-12,.75f,PAPER);
        if(!status.isBlank())paragraph(g,status,6,activity+11,uiWidth-12,navTop()-activity-14,.66f,PAPER);
        else if(recentTransactions.isEmpty())text(g,tr("dusmp_phone.activity_empty"),6,activity+12,uiWidth-12,.64f,MUTED);
        else{
            var recent=recentTransactions.get(0).getAsJsonObject();
            text(g,PhoneScreen.str(recent,"counterparty"),6,activity+12,(uiWidth-18)/2,.65f,PAPER);
            text(g,(recent.get("outgoing").getAsBoolean()?"−":"+")+money(recent.get("amountCents").getAsLong()),uiWidth/2,activity+12,uiWidth/2-6,.65f,PAPER);
        }
    }
    private void renderTransfer(GuiGraphics g){
        if(status.isBlank())text(g,tr("dusmp_phone.send_money"),6,27,uiWidth-12,.95f,PAPER);
        else paragraph(g,status,6,25,uiWidth-12,17,.66f,AMBER);
        text(g,tr("dusmp_phone.who"),6,43,uiWidth-12,.7f,MUTED);
        text(g,tr("dusmp_phone.amount_du"),6,78,uiWidth-12,.7f,MUTED);
    }
    private void renderReview(GuiGraphics g){
        if(status.isBlank())text(g,tr("dusmp_phone.send_review"),6,27,uiWidth-12,.95f,PAPER);
        else paragraph(g,status,6,25,uiWidth-12,17,.66f,AMBER);
        box(g,6,43,uiWidth-12,45,SURFACE);
        text(g,PhoneScreen.str(recipientProfile,"name"),12,48,uiWidth-24,.85f,PAPER);
        text(g,"#"+PhoneScreen.str(recipientProfile,"number"),12,59,uiWidth-24,.7f,MUTED);
        text(g,money(Long.parseLong(amountValue)*100),12,71,uiWidth-24,1.2f,PAPER);
    }
    private void renderStatement(GuiGraphics g){
        text(g,tr("dusmp_phone.statement"),6,27,uiWidth-12,1.05f,PAPER);
        text(g,tr("dusmp_phone.balance",money(cents())),6,36,uiWidth-12,.62f,MUTED);
        if(transactions.isEmpty())paragraph(g,status.isBlank()?tr("dusmp_phone.statement_empty"):status,6,57,uiWidth-12,25,.76f,MUTED);
    }
    private void renderProfile(GuiGraphics g){
        if(status.isBlank())text(g,tr("dusmp_phone.your_profile"),6,28,uiWidth-12,.9f,PAPER);
        else paragraph(g,status,6,25,uiWidth-12,17,.6f,MUTED);
        box(g,6,45,uiWidth-12,58,SURFACE);
        text(g,PhoneScreen.str(account,"name"),12,52,uiWidth-24,1.05f,PAPER);
        text(g,tr("dusmp_phone.your_account"),12,68,uiWidth-24,.65f,MUTED);
        text(g,PhoneScreen.str(account,"number"),12,78,uiWidth-24,1.05f,PAPER);
        String nationality=PhoneScreen.str(account,"nationality");
        if(!nationality.isBlank())text(g,nationality,12,93,uiWidth-24,.65f,MUTED);
    }
    private void renderShops(GuiGraphics g){
        text(g,tr("dusmp_phone.shops_nearby"),6,27,uiWidth-12,.95f,PAPER);
        if(shops.isEmpty())paragraph(g,status.isBlank()?tr("dusmp_phone.shops_empty"):status,6,53,uiWidth-12,42,.76f,MUTED);
    }
    private void drawShopScrollBar(GuiGraphics g){
        int visible=shopList.height(),pitch=size(30);
        int content=(shops.size()-1)*pitch+size(27);
        if(content<=visible)return;
        var anchor=shopList.anchor();
        if(anchor==null)return;
        int offset=anchor.index()*pitch+anchor.pixelsFromStart();
        int thumb=Math.max(size(8),visible*visible/content);
        int left=px(uiWidth-8),top=py(42);
        int thumbTop=top+Math.round((visible-thumb)*offset/(float)(content-visible));
        g.fill(left,top,left+size(2),top+visible,LINE);
        g.fill(left,thumbTop,left+size(2),thumbTop+thumb,MINT);
    }
    private void renderShopReview(GuiGraphics g){
        if(status.isBlank())text(g,tr("dusmp_phone.purchase_review"),6,27,uiWidth-12,.95f,PAPER);
        else paragraph(g,status,6,25,uiWidth-12,17,.66f,AMBER);
        box(g,6,43,uiWidth-12,42,SURFACE);
        text(g,itemName(selectedShop),12,49,uiWidth-24,.85f,PAPER);
        text(g,PhoneScreen.str(selectedShop,"ownerName"),12,61,uiWidth-24,.65f,MUTED);
        String total;try{total=money(Math.multiplyExact(selectedShop.get("priceCents").getAsLong(),quantity));}catch(ArithmeticException error){total=tr("dusmp_phone.amount_large");}
        text(g,total,12,73,uiWidth-24,.95f,PAPER);
        text(g,Integer.toString(quantity),uiWidth/2-8,navTop()-41,16,.85f,PAPER);
    }
    private static String when(JsonObject row){
        return row.has("timestamp")?DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT).withLocale(PhoneI18n.locale()).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(row.get("timestamp").getAsLong())):"";
    }
    private String receiptText(){
        if(receipt.isEmpty())return tr("dusmp_phone.payment_done");
        return tr("dusmp_phone.receipt_text",PhoneScreen.str(receipt,"id"),when(receipt),money(receipt.get("amountCents").getAsLong()),PhoneScreen.str(receipt,"counterparty"),tr(PhoneScreen.str(receipt,"kind").equals("commerce")?"dusmp_phone.purchase":"dusmp_phone.sent"));
    }
    private void renderReceipt(GuiGraphics g){
        text(g,status.equals(tr("dusmp_phone.copied"))?status:tr("dusmp_phone.receipt"),6,27,uiWidth-12,.95f,PAPER);
        box(g,6,43,uiWidth-12,42,SURFACE);
        if(receipt.isEmpty()){paragraph(g,tr("dusmp_phone.payment_done_details"),12,50,uiWidth-24,30,.75f,PAPER);return;}
        text(g,money(receipt.get("amountCents").getAsLong()),12,49,uiWidth-24,1.1f,PAPER);
        text(g,PhoneScreen.str(receipt,"counterparty"),12,63,uiWidth-24,.8f,PAPER);
        text(g,when(receipt),12,75,uiWidth-24,.65f,MUTED);
    }
    private final class TransactionRow extends Button{
        private final JsonObject row;
        TransactionRow(int left,int top,int width,int height,JsonObject row){
            super(left,top,width,height,Component.literal(tr("dusmp_phone.transaction_row",PhoneScreen.str(row,"id"))),button->{receipt=row;show(Page.RECEIPT);},DEFAULT_NARRATION);this.row=row;
        }
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float dt){
            DuOsTheme.cut(g,getX(),getY(),getWidth(),getHeight(),size(3),isHoveredOrFocused()?accentSurface(RAISED,24):SURFACE);
            int half=getWidth()/2;
            textAt(g,PhoneScreen.str(row,"counterparty"),getX()+size(4),getY()+size(3),half-size(7),.72f*unit,PAPER);
            boolean outgoing=row.get("outgoing").getAsBoolean();
            textAt(g,(outgoing?"−":"+")+money(row.get("amountCents").getAsLong()),getX()+half,getY()+size(3),half-size(4),.72f*unit,outgoing?PAPER:MINT);
            String kind = switch (PhoneScreen.str(row, "kind")) {
                case "commerce" -> tr("dusmp_phone.purchase");
                default -> outgoing ? tr("dusmp_phone.sent") : tr("dusmp_phone.received");
            };
            textAt(g,kind+" · "+when(row),getX()+size(4),getY()+size(13),getWidth()-size(8),.58f*unit,MUTED);
        }
    }
    private final class WalletField extends EditBox{
        WalletField(int left,int top,int width,int height,String label){
            super(PaybroScreen.this.font,left,top,width,height,Component.literal(label));
            setBordered(false);setTextColor(PAPER);setTextColorUneditable(MUTED);setTextShadow(false);
        }
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float dt){
            int pad=size(4);
            DuOsTheme.cut(g,getX()-pad,getY(),getWidth()+pad*2,getHeight(),size(3),isFocused()?PAPER:LINE);
            DuOsTheme.cut(g,getX()-pad+1,getY()+1,getWidth()+pad*2-2,getHeight()-2,size(2),SURFACE);
            g.enableScissor(getX(),getY()+1,getRight(),getBottom()-1);
            g.pose().pushPose();
            try{
                g.pose().translate(0,Math.max(0,(getHeight()-PaybroScreen.this.font.lineHeight)/2),0);
                super.renderWidget(g,mx,my,dt);
            }finally{g.pose().popPose();g.disableScissor();}
        }
    }
    private final class ShopRow extends Button implements PhoneViewport.Clipped {
        private final JsonObject shop;
        private final ItemStack stack;
        private int clipTop,clipBottom;
        ShopRow(int width,int height,JsonObject shop){
            super(0,0,width,height,Component.literal(tr("dusmp_phone.buy_item",itemName(shop))),button->{
                selectedShop=shop;quantity=1;paymentId=UUID.randomUUID();show(Page.SHOP_REVIEW);
            },DEFAULT_NARRATION);
            this.shop=shop;
            ResourceLocation item=ResourceLocation.tryParse(PhoneScreen.str(shop,"itemId"));
            stack=item==null?ItemStack.EMPTY:BuiltInRegistries.ITEM.get(item).getDefaultInstance();
            active=shop.get("stock").getAsInt()>0;
        }
        @Override public void clipRows(int top,int bottom){clipTop=top;clipBottom=bottom;}
        @Override public boolean isMouseOver(double mx,double my){return my>=clipTop && my<clipBottom && super.isMouseOver(mx,my);}
        @Override protected boolean clicked(double mx,double my){return my>=clipTop && my<clipBottom && super.clicked(mx,my);}
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
            int left=getX(),top=getY(),wide=getWidth(),high=getHeight();
            cut(g,left,top,wide,high,size(2),isHoveredOrFocused()?MINT:LINE);
            cut(g,left+1,top+1,wide-2,high-2,size(2),isHoveredOrFocused()?accentSurface(RAISED,30):SURFACE);
            drawItem(g,stack,left+size(4),top+(high-size(17))/2,size(17));
            int tx=left+size(25),room=wide-size(29);
            textAt(g,itemName(shop),tx,top+size(3),room,.8f*unit,active?PAPER:MUTED);
            textAt(g,PhoneScreen.str(shop,"ownerName"),tx,top+size(12),room,.62f*unit,MUTED);
            textAt(g,money(shop.get("priceCents").getAsLong())+" · "+tr("dusmp_phone.units",shop.get("stock").getAsInt()),tx,top+size(19),room,.65f*unit,PAPER);
        }
    }
    private void drawItem(GuiGraphics g,ItemStack stack,int left,int top,int pixels){
        if(stack.isEmpty())return;
        g.pose().pushPose();g.pose().translate(left,top,0);g.pose().scale(pixels/16f,pixels/16f,1);
        g.renderItem(stack,0,0);g.pose().popPose();
    }
    private void drawGlyph(GuiGraphics g,Glyph glyph,int left,int top,int pixels){
        switch(glyph){
            case WALLET -> DuOsTheme.icon(g,AppTile.App.PAYBRO,left,top,pixels);
            case PROFILE -> DuOsTheme.icon(g,AppTile.App.CONTACTS,left,top,pixels);
            case SEND -> actionIcon(g,13,left,top,pixels);
            case EDIT -> actionIcon(g,9,left,top,pixels);
            case CONFIRM -> actionIcon(g,5,left,top,pixels);
            case SHOP -> drawItem(g,SHOP_ICON,left,top,pixels);
            case STATEMENT -> drawItem(g,STATEMENT_ICON,left,top,pixels);
            case COPY -> {
                g.pose().pushPose();g.pose().translate(left,top,0);g.pose().scale(pixels/8f,pixels/8f,1);
                ChatHudStyle.Icon.COPY.draw(g,0,0,PAPER);g.pose().popPose();
            }
            case PLUS,MINUS -> {
                int center=pixels/2;
                g.fill(left+1,top+center,left+pixels-1,top+center+1,PAPER);
                if(glyph==Glyph.PLUS)g.fill(left+center,top+1,left+center+1,top+pixels-1,PAPER);
            }
            case PREVIOUS,NEXT,RETRY -> {
                int direction=glyph==Glyph.NEXT?1:-1,center=pixels/2;
                for(int i=0;i<=center-1;i++){
                    int gx=left+center+direction*(center/2-i);
                    g.fill(gx,top+center-i,gx+2,top+center-i+1,PAPER);
                    g.fill(gx,top+center+i,gx+2,top+center+i+1,PAPER);
                }
            }
        }
    }
    private final class WalletButton extends Button {
        private final Glyph icon;
        private final boolean primary,iconOnly;
        private boolean selected;
        WalletButton(int left,int top,int width,int height,String label,Glyph icon,boolean primary,boolean iconOnly,Runnable run){
            super(left,top,width,height,Component.literal(label),button->run.run(),DEFAULT_NARRATION);
            this.icon=icon;this.primary=primary;this.iconOnly=iconOnly;
            setTooltip(Tooltip.create(getMessage()));
        }
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float dt){
            int left=getX(),top=getY(),wide=getWidth(),high=getHeight();
            boolean hot=isHoveredOrFocused();
            int fill=selected||primary?accentSurface(RAISED,48):SURFACE;
            cut(g,left,top,wide,high,2,hot?MINT:LINE);
            cut(g,left+1,top+1,wide-2,high-2,2,hot?accentSurface(fill,27):fill);
            if(selected)g.fill(left+3,top+high-3,left+wide-3,top+high-2,DuOsTheme.accent());
            int n=Math.min(high-size(5),size(iconOnly?15:12));
            int gap=size(3),available=wide-n-gap-size(5);
            String caption=getMessage().getString();
            float scale=Math.min(.76f*unit,(float)available/Math.max(1,font.width(caption)));
            boolean label=!iconOnly && scale>=.58f*unit;
            int start=left+(wide-n-(label?gap+Math.round(font.width(caption)*scale):0))/2;
            drawGlyph(g,icon,start,top+(high-n)/2,n);
            if(label)textAt(g,caption,start+n+gap,top+(high-font.lineHeight*scale)/2,available,scale,PAPER);
        }
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(shopList!=null && dy!=0 && shopList.contains(mx,my)){
            shopScroll.move(-dy*size(26));
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public void shiftPhone(int dx,int dy){
        x+=dx;y+=dy;
        if(shopList!=null)shopList.shift(dx,dy);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override public void onClose(){
        switch(page){
            case OPENING,HOME -> minecraft.setScreen(parent);
            case REVIEW -> show(Page.TRANSFER);
            case SHOP_REVIEW -> openShops(false);
            default -> show(Page.HOME);
        }
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){onClose();return true;}
        if(shopList!=null && (key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP || key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN)){
            shopScroll.move((key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN?1:-1)*shopList.height());
            return true;
        }
        return super.keyPressed(key,scan,mods);
    }
}
