package net.dusmp.phone;

import com.google.gson.*;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

final class PhoneScreen extends Screen implements Media.Target, PhoneWindow.Surface {
    static PhoneScreen visible(Screen screen){
        if(screen instanceof PhoneScreen phone)return phone;
        if(screen instanceof MessageReactionPicker picker)return picker.conversation();
        return screen instanceof ChatEmojiPicker picker?picker.conversation():null;
    }
    public boolean isHandsetWindow(){return handset();}
    public void shiftPhone(int dx,int dy){x+=dx;y+=dy;pictureX+=dx;pictureY+=dy;popupX+=dx;popupY+=dy;if(viewport!=null)viewport.shift(dx,dy);}

    private static final Map<String,TeamDrafts.Draft> drafts=new HashMap<>();
    private static final TeamDrafts teamDrafts=new TeamDrafts();
    private String expectedTeam="",currentTeam="",replyPreview="";
    private record SendAttempt(String signature,String op){}
    private static final Map<String,SendAttempt> attempts=new HashMap<>();
    private static JsonObject pendingGlobal;
    private static long lastGlobalAttempt;
    private boolean globalRelayReady;
    private boolean ownMessage;
    private boolean draftPhoto,restoreThread;
    private String editId="",editOriginal="",editTeam="";
    private record ThreadPosition(String thread,long cursor,List<Long> earlier,int first,String anchor,int offset){}
    private ThreadPosition returnPosition;
    private boolean threadMuted;
    private String groupIcon="";
    private List<String> groupIcons=List.of();
    private int popupX,popupY;
    private JsonObject popupRow;
    private boolean reactionMenu;
    private long nextOlderRefresh;
    private final Set<String> currentGroupMembers=new HashSet<>();
    private String pickerNumber="";
    private final List<Button> popupButtons=new ArrayList<>();
    private boolean socialRefresh;
    private long nextSocialRefresh;
    void unreadChanged(){
        if(page.equals("Messages") || page.equals("Home"))socialRefresh=true;
    }
    void quackChanged(JsonObject result){
        if(page.equals("Home") || page.equals("Quack"))drawControls();
        if(page.equals("Mentions") && before==0 && windowPages.size()<=1 && motion.atStart())socialRefresh=true;
        var latest=result.get("quackLatest");
        if(page.equals("Story") && latest!=null && latest.isJsonObject() && selectedId.equals(str(latest.getAsJsonObject(),"story"))){
            checkStoryTags=true;nextCommentsRefresh=0;
        }
    }
    private Calls.Person participant;
    private int settingsState;
    private long busySince,sentUntil;
    private String progress="Working…";
    private static String routePage(String name){return switch(name){case "DuSocial","Social"->"Messages";case "DuStories"->"Quack";case "Voice"->"Calls";default->name;};}
    static void openParticipant(Calls.Person p){
        var screen=new PhoneScreen("Participant");screen.participant=p;Handset.mc.setScreen(screen);
    }
    private void memberAction(String label,int index,Runnable action){
        addRenderableWidget(new DuOsButton(x+8+index*22,y+31,20,20,label,DuOsButton.Style.ICON,action));
    }
    private void socialTabs(){
        headerTools=2;
        socialTab("Chats","Messages",SocialControl.Icon.CHATS,1);
        socialTab("Calls","Calls",SocialControl.Icon.CALL,0);
    }
    private void socialTab(String label,String target,SocialControl.Icon icon,int slot){
        boolean selected=page.equals(target);
        var tab=new SocialControl(x+w-27-slot*22,y+7,19,19,label,icon,"",selected,()->{
            if(!selected)go(target);
        });
        if(selected)tab.setTooltip(Tooltip.create(Component.literal(label+" (selected)")));
        addRenderableWidget(tab);
    }
    void socialAction(String name,String caption,SocialControl.Icon icon,int index,int count,Runnable action){
        int space=(w-14)/count,side=Math.min(28,space-4);
        int left=x+7+index*space+(space-side)/2,upper=y+(page.equals("Calls")?54:33);
        var tile=new SocialControl(left,upper,side,side,name,icon,"",false,action);
        tile.setCaption(caption,space-2);
        addRenderableWidget(tile);
    }
    private void sent(String destination){
        status="Sent";sentUntil=System.nanoTime()+1_300_000_000L;
        if(destination.startsWith("dm:") || destination.startsWith("group:"))PhoneSounds.effect("sent");
    }
    private static boolean transientRead(String error){
        return error.startsWith("Phone network") || error.startsWith("Phone request timed out")
            || error.startsWith("Phone is busy") || error.startsWith("Phone transfers are busy")
            || error.startsWith("Phone read queue") || error.startsWith("Service unavailable");
    }

    private final String origin;
    private String page,thread="",status="",reply="",asset="",selectedId="",selectedText="",selectedQuote="", listMode="";
    private String formAction="",formHint="",formOrigin="",selectedType="",attached="", title="",photoBack="",credit="";
    private String namedAttachment="",attachmentName="",attachmentKind="";
    private record GallerySource(String page,String photo) {}
    private GallerySource gallerySource;
    private String contactName="",contactNumber="",contactId="",contactAliasValue="",formValue="";
    private int x,y,w,h,top,first,clock,generation,visible;
    private int transcriptHeight,drawnEntries;
    private final Map<Long,Long> chatPageUpper=new HashMap<>();
    private int sourceW,sourceH,pictureX,pictureY,pictureWidth,pictureHeight;
    private int cropX,cropY,cropEndX,cropEndY;
    private boolean pickingCrop,hadHistory;
    private String latest="";
    private final PhoneThumbs thumbs=new PhoneThumbs();
    private final HomePhoto homePhoto=new HomePhoto();
    private HomeLayout homeLayout;
    private static PlayerPose lastHomeAnimation;
    private PlayerPose homeAnimation;
    private PlayerPreview homePlayer;
    private final ArrayDeque<Long> pages=new ArrayDeque<>();
    private final PhoneScroll motion=new PhoneScroll();
    private PhoneViewport<?> viewport;
    private Button scrollNewer,scrollOlder;
    private long pageOrigin,knownEnd=-1;
    private int pageDirection;
    private record ListPage(long cursor,List<JsonObject> rows){}
    private final Deque<ListPage> windowPages=new ArrayDeque<>();
    private int rowsBeforeWindow,anchorOffset;
    private String anchorId="";
    private double pageImpulse;
    private long before;
    private JsonObject data=new JsonObject();
    private JsonObject selectedStory=new JsonObject();
    private JsonObject selectedComment=new JsonObject();
    private String commentDraft="",commentOp="",commentSentText="",deleteCommentOp="";
    private long nextCommentsRefresh;
    private boolean checkStoryTags,storyFromMentions;
    private static final String TAG_HINT="Tag a player with @name, @{Display Name} or @123. Shift+Enter adds a line break.";
    private String storyQuery="",storySearchText="";
    private long searchAt;
    private EditBox storySearch;
    private boolean detailWasStory;
    private List<JsonObject> entries=List.of();
    private EditBox field;
    private SlateCommandBar commandBar;
    private String commandText;
    private String initialChatText="";
    private ResourceLocation picture;
    private int picW,picH;
    private boolean loading,reading,readError,started;
    private long lastCombinedPoll;
    private int detailLine,detailWidth=-1;
    private String detailValue="";
    private int selectedDuration;
    private int composerExtra;
    private List<net.minecraft.util.FormattedCharSequence> detailWrapped=List.of();
    PhoneScreen(String page) { super(Component.literal(page.equals("Conversation")?"Chat":"DuOS")); this.page=routePage(page); origin=this.page; }
    static void clearSession() {lastHomeAnimation=null;drafts.clear();attempts.clear();teamDrafts.clear();pendingGlobal=null;lastGlobalAttempt=0;}
    static void chat(String thread) {
        Handset.mc.setScreen(chatEntry(thread,""));
    }
    static PhoneScreen chatEntry(String thread,String initial) {
        if(Handset.mc.screen instanceof PhoneScreen previous)previous.remember();
        PhoneScreen screen=new PhoneScreen("Conversation");
        screen.selectThread(thread,thread.equals("global")?"Global":"Team");
        if(thread.equals("team")){
            screen.currentTeam=Handset.teamAudience();
            teamDrafts.rememberName(screen.currentTeam,Handset.teamName());
            screen.loadTeam(teamDrafts.initial(screen.currentTeam));
        }
        Handset.rememberHudTab(thread);
        screen.initialChatText=initial;return screen;
    }
    private void button(String label,int dx,int dy,int width,Runnable action) {
        if(hud() || page.equals("Conversation") && !label.equals("<")){
            addRenderableWidget(ChatHudStyle.control(label,x+dx,y+dy,width,17,null,false,false,action));
            return;
        }
        var style=switch(label){
            case "<" -> DuOsButton.Style.BACK;
            case "Sound on","Silent" -> DuOsButton.Style.QUIET;
            case "Accept call","New group","New message","Capture","Confirm","Post","Like" -> DuOsButton.Style.PRIMARY;
            case "Hang up","Decline call","Delete post","Delete message","Remove" -> DuOsButton.Style.DANGER;
            default -> DuOsButton.Style.NORMAL;
        };
        addRenderableWidget(new DuOsButton(x+dx,y+dy,width,17,label,style,action));
    }
    private void bottomAction(String label,Runnable action){
        addRenderableWidget(new DuOsButton(x+8,y+h-46,w-16,24,label,DuOsButton.Style.FOOTER,action));
    }
    private void contactAction(String label,int index,int row,Runnable action){
        addRenderableWidget(new DuOsButton(x+10,y+65+index*(row+2),w-20,row,label,DuOsButton.Style.NORMAL,action));
    }
    private void openMemberPicker(){
        currentGroupMembers.clear();
        for(var member:entries)currentGroupMembers.add(str(member,"id"));
        pickerNumber="";go("Add member");
    }
    private void addMember(String number){
        if(!number.matches("[0-9]{3}")){status="Enter all 3 digits";return;}
        call("add",params("thread",thread,"number",number),r->go("Members"));
    }
    private void submitPickerNumber(){
        if(page.equals("Add member")){addMember(pickerNumber);return;}
        if(pickerNumber.length()!=3){status="Enter all 3 digits";return;}
        openDirect(params("number",pickerNumber));
    }
    private void openDirect(JsonObject recipient){
        call("dm",recipient,r->{selectThread(str(r,"thread"),str(r,"title"));go("Conversation");});
    }
    private int headerTools;
    private void toolbar(String label,int slot,Runnable action){
        headerTools=Math.max(headerTools,slot+1);
        addRenderableWidget(new DuOsButton(x+w-27-slot*21,y+8,18,18,label,DuOsButton.Style.ICON,action));
    }
    private void input(String hint,int row,int max,String value) {
        field=formAction.equals("post")||formAction.equals("edit_message")?new ParagraphField(font,x+10,y+row,w-20,17,Component.literal(hint),max):new EditBox(font,x+10,y+row,w-20,17,Component.literal(hint));
        field.setMaxLength(max); field.setHint(Component.literal(hint)); field.setValue(value);
        addRenderableWidget(field);
    }
    private String value() {return field==null?"":field.getValue().strip();}
    private JsonObject params(String... pairs) {
        var q=new JsonObject();
        for(int i=0;i<pairs.length;i+=2) q.addProperty(pairs[i],pairs[i+1]);
        return q;
    }
    private void call(String action,JsonObject q,Consumer<JsonObject> gate) {
        if (loading) return;
        busySince=System.nanoTime();progress=switch(action){
            case "send","stage_global"->"Sending…";case "upload"->"Uploading…";case "print"->"Printing…";
            case "save","contact"->"Saving…";default->"Working…";
        };
        loading=true;
        int view=generation;
        Handset.request(action,q,r->{
            if(view!=generation)return;
            loading=false;
            if(Handset.mc.screen!=this)return;
            if(r.has("error")) {
                String error=str(r,"error");
                if((action.equals("story_comment") || action.equals("delete_story_comment")) && error.equals("Post unavailable"))go("Quack");
                else if(action.equals("delete_story_comment") && error.equals("Comment unavailable"))openStory();
                else if(page.equals("New chat") && action.equals("dm") && q.has("recipient"))nextSocialRefresh=0;
                status=error;return;
            }
            status=""; gate.accept(r);
        });
    }
    @Override protected void init() {
        if(thread.equals("team") && !Handset.teamAudience().equals(currentTeam))
            teamChanged(Handset.teamAudience(),Handset.teamName());
        if(hud()){
            w=ChatHudStyle.width(width);h=ChatHudStyle.height(height);x=1;y=height-h-1;
        }else{
            h=CallBanner.contentHeight(height);
            w=CallBanner.phoneWidth(width,height);x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        }
        drawControls();
        if (!started) {started=true; refresh();}
    }
    private void remember() {
        if(commandText!=null)return;
        if(thread.equals("team")){
            String text=page.equals("Conversation") && field!=null?field.getValue():teamDrafts.get(expectedTeam).text();
            teamDrafts.save(expectedTeam,new TeamDrafts.Draft(text,attached,reply,replyPreview));
        }else if(page.equals("Conversation") && field!=null){
            var draft=new TeamDrafts.Draft(field.getValue(),attached,reply,replyPreview);
            if(draft.hasContent())drafts.put(thread,draft);else drafts.remove(thread);
        }
    }
    private void selectThread(String id,String name){
        thread=id;title=name;threadMuted=false;groupIcon="";popupRow=null;
        var draft=drafts.getOrDefault(id,TeamDrafts.Draft.EMPTY);
        attached=draft.attachment();reply=draft.reply();replyPreview=draft.quote();
    }
    private void loadTeam(String key){
        expectedTeam=key;var draft=teamDrafts.get(key);
        attached=draft.attachment();reply=draft.reply();replyPreview=draft.quote();
    }
    void teamChanged(String key,String name){
        if(!thread.equals("team"))return;
        teamDrafts.rememberName(key,name);
        if(key.equals(currentTeam) && !expectedTeam.isEmpty())return;
        remember();currentTeam=key;
        if(expectedTeam.isEmpty())loadTeam(key);
        if(page.equals("Conversation") && minecraft!=null)drawControls();
    }
    private boolean staleTeam(){return thread.equals("team") && !expectedTeam.equals(currentTeam);}
    private void retargetTeam(boolean move,boolean discard){
        remember();
        if(move)teamDrafts.move(expectedTeam,currentTeam);
        else if(discard)teamDrafts.save(expectedTeam,TeamDrafts.Draft.EMPTY);
        field=null;loadTeam(currentTeam);teamDrafts.select(currentTeam);entries=List.of();data=new JsonObject();latest="";hadHistory=false;
        latestPage();drawControls();refresh();
    }
    boolean chatHud(){return hud();}
    private boolean hud(){return origin.equals("Conversation") && (thread.equals("team") || thread.equals("global"));}
    void nativeHistoryChanged(){if(hud() && page.equals("Conversation") && before==0 && first==0)drawControls();}
    void relayArrived(){if(page.equals("Conversation") && thread.equals("global") && before==0 && first==0)drawControls();}
    boolean socialConversation(){return page.equals("Conversation") && !hud();}
    private ChatEmojiPicker socialKeyboard(){
        return socialConversation() && minecraft.screen instanceof ChatEmojiPicker picker && picker.conversation()==this?picker:null;
    }
    private void chatIcon(String label,int left,int bar,ChatHudStyle.Icon icon,Runnable action){
        addRenderableWidget(ChatHudStyle.control(label,left,bar,15,13,icon,false,true,action));
    }
    private void composer(boolean restoreFocus,int cursor){
        if(!hud()){
            socialComposer(restoreFocus,cursor);
            return;
        }
        boolean global=hud(),waiting=thread.equals("global") && pendingGlobal!=null;
        int left=global?4:x+8,end=global?width-5:x+w-9,bar=global?height-15:y+h-32;
        if(waiting){
            int retryWidth=65;end-=retryWidth+48;
            addRenderableWidget(ChatHudStyle.control("Retry Global",end,bar,retryWidth,13,null,false,false,this::retryGlobal));
            addRenderableWidget(ChatHudStyle.control("Discard",end+retryWidth+1,bar,47,13,null,false,false,this::cancelGlobal));
        }else{
            chatIcon(attached.isEmpty()?"Send":"Send attachment",end-=15,bar,ChatHudStyle.Icon.SEND,this::send);
            chatIcon("Mic",end-=15,bar,ChatHudStyle.Icon.MIC,()->Voice.record(this));
            chatIcon("Sticker",end-=15,bar,ChatHudStyle.Icon.STICKER,()->{listMode="attach";go("Stickers");});
            chatIcon("Photo",end-=15,bar,ChatHudStyle.Icon.PHOTO,()->{listMode="attach";go("Gallery");});
            chatIcon("Emoji",end-=15,bar,ChatHudStyle.Icon.EMOJI,this::emoji);
            if(thread.startsWith("group:"))chatIcon("Group",end-=15,bar,ChatHudStyle.Icon.GROUP,()->go("Members"));
            if(thread.startsWith("dm:") || thread.startsWith("group:"))chatIcon("Call",end-=15,bar,ChatHudStyle.Icon.CALL,()->Voice.call(this,thread));
        }
        String target=thread.equals("team")?"Team · "+destination():destination();
        String hint=reply.isEmpty()?"Message "+target:"Reply to "+replyPreview;
        field=new ParagraphField(font,left+3,bar+3,Math.max(15,end-left-5),10,Component.literal(hint),512);
        field.setBordered(false);
        field.setValue(thread.equals("team")?teamDrafts.get(expectedTeam).text():drafts.getOrDefault(thread,TeamDrafts.Draft.EMPTY).text());
        if(!initialChatText.isEmpty()){field.setValue(initialChatText);initialChatText="";}
        field.setHint(Component.literal(font.plainSubstrByWidth(hint.replace('\n',' '),Math.max(1,field.getWidth()-2))));
        field.setEditable(!waiting);addRenderableWidget(field);
        if(global && !waiting){
            commandBar=null;
            if(commandText!=null)field.setValue(commandText);
            field.setResponder(this::commandEdited);
            if(field.getValue().startsWith("/"))commandEdited(field.getValue());
        }
        if(restoreFocus || global){setFocused(field);if(cursor>=0)field.setCursorPosition(Math.min(cursor,field.getValue().length()));}
    }
    private void socialSurface(GuiGraphics g){
        DuOsTheme.cut(g,x+6,y+5,w-12,25,3,DuOsTheme.SURFACE);
        g.fill(x+8,y+30,x+w-8,y+31,DuOsTheme.LINE);
        boolean group=thread.startsWith("group:");
        boolean narrow=w<152;
        if(!group && !narrow){
            var pair=thread.split(":");
            String id=pair.length==3?(pair[1].equals(minecraft.player.getStringUUID())?pair[2]:pair[1]):"";
            PhoneHeads.draw(g,id,title,x+32,y+9,16);
        }
        int titleLeft=narrow?28:55,titleRoom=narrow?w-(group?66:47)-titleLeft:w-112;
        String header=font.plainSubstrByWidth(title,Math.max(1,titleRoom));
        g.drawString(font,header,x+titleLeft,y+(narrow?13:8),DuOsTheme.PAPER,false);
        if(!narrow){
            g.pose().pushPose();g.pose().translate(x+titleLeft,y+19,0);g.pose().scale(.75f,.75f,1);
            String subtitle=group?"Group chat":"Direct message";
            if(font.width(subtitle)*.75f>titleRoom)subtitle=group?"Group":"DM";
            g.drawString(font,subtitle,0,0,DuOsTheme.MUTED,false);g.pose().popPose();
        }
        var keyboard=socialKeyboard();
        if(keyboard==null){
            DuOsTheme.cut(g,x+8,y+h-73-composerExtra,w-47,24+composerExtra,5,DuOsTheme.LINE);
            DuOsTheme.cut(g,x+9,y+h-72-composerExtra,w-49,22+composerExtra,4,DuOsTheme.SURFACE);
        }
        if(!reply.isEmpty()){
            int quoteY=keyboard==null?y+h-89-composerExtra:keyboard.top()-15;
            DuOsTheme.cut(g,x+9,quoteY,w-18,13,2,DuOsTheme.RAISED);g.fill(x+12,quoteY+2,x+14,quoteY+11,DuOsTheme.MINT);
            g.drawString(font,font.plainSubstrByWidth(replyPreview,w-54),x+18,quoteY+3,DuOsTheme.PAPER,false);
        }
    }
    private void socialButton(String name,SocialControl.Icon icon,int dx,int dy,int width,int height,Runnable action){
        addRenderableWidget(new SocialControl(x+dx,y+dy,width,height,name,icon,
            icon==SocialControl.Icon.GROUP?groupIcon:"",icon==SocialControl.Icon.MUTED,action));
    }
    private void socialComposer(boolean restoreFocus,int cursor){
        boolean group=thread.startsWith("group:");
        boolean narrow=w<152;int side=narrow?16:20,barY=narrow?9:7;
        if(group)socialButton("Group",SocialControl.Icon.GROUP,narrow?w-62:29,barY,side,side,()->go("Members"));
        socialButton(threadMuted?"Unmute conversation":"Mute conversation",threadMuted?SocialControl.Icon.MUTED:SocialControl.Icon.BELL,
            narrow?w-43:w-54,barY,side,side,()->{
                var q=params("thread",thread);q.addProperty("muted",!threadMuted);
                call("mute_thread",q,r->{threadMuted=r.get("muted").getAsBoolean();drawControls();});
            });
        socialButton("Call",SocialControl.Icon.CALL,narrow?w-24:w-29,barY,side,side,()->Voice.call(this,thread));
        if(socialKeyboard()!=null)return;
        var paragraph=new ParagraphField(font,x+15,y+h-65,w-57,11,Component.literal("Message"),512);
        paragraph.wrap(h>=193?3:2);field=paragraph;
        field.setBordered(false);field.setTextColor(DuOsTheme.PAPER);field.setValue(drafts.getOrDefault(thread,TeamDrafts.Draft.EMPTY).text());
        composerExtra=(paragraph.rows()-1)*font.lineHeight;field.setY(y+h-65-composerExtra);field.setHeight(11+composerExtra);
        addRenderableWidget(field);
        if(restoreFocus){setFocused(field);if(cursor>=0)field.moveCursorTo(Math.min(cursor,field.getValue().length()),false);}
        socialButton(attached.isEmpty()?"Send":"Send attachment",SocialControl.Icon.SEND,w-33,h-73,24,24,this::send);
        int bar=h-46,cell=Math.min(23,(w-29)/4),gap=(w-18-4*cell)/3;
        socialButton("Emoji",SocialControl.Icon.EMOJI,9,bar,cell,cell,this::emoji);
        socialButton("Photo",SocialControl.Icon.PHOTO,9+cell+gap,bar,cell,cell,()->{listMode="attach";go("Gallery");});
        socialButton("Sticker",SocialControl.Icon.STICKER,9+2*(cell+gap),bar,cell,cell,()->{listMode="attach";go("Stickers");});
        socialButton("Mic",SocialControl.Icon.MIC,w-9-cell,bar,cell,cell,()->Voice.record(this));
        if(!reply.isEmpty())addRenderableWidget(new DuOsButton(x+w-30,y+h-89-composerExtra,20,12,"×",DuOsButton.Style.QUIET,()->{
            reply="";replyPreview="";drawControls();
        })).setTooltip(Tooltip.create(Component.literal("Cancel reply")));
    }
    private void drawSocialRows(){
        var keyboard=socialKeyboard();
        top=34;int composerTop=keyboard==null?y+h-77-composerExtra:keyboard.top()-2;
        int bottom=composerTop-(reply.isEmpty()?0:15);
        int tray=attachmentSpace();
        if(keyboard!=null && bottom-y-top-tray<16)tray=0;
        bottom-=tray;int room=bottom-y-top;
        if(tray>0)attachmentControls(bottom+1);
        var cells=new PhoneViewport.Cell[entries.size()];var bubbles=new ArrayList<SocialBubble>(entries.size());
        int content=0;
        for(int i=0;i<entries.size();i++){
            var row=entries.get(i);
            var bubble=new SocialBubble(4,w-20,0,Math.max(28,room),row,thumbs,b->{
                motion.stop();
                reactionMenu=false;popupRow=b.row();popupX=b.mine()?b.getX()+b.getWidth()-94:b.getX();popupY=b.getY()+7;drawControls();
            },()->quickAction("Reply",row),()->openSocialAttachment(row),()->choose(row),()->quickAction("React",row));
            bubble.setReactionHandler(value->react(row,value),()->openAllReactions(row,true));
            bubbles.add(bubble);cells[i]=new PhoneViewport.Cell(bubble.getX(),content,bubble.getHeight());content+=bubble.getHeight()+4;
        }
        startViewport(room,true,cells,bubbles::get);
        if(popupRow!=null){
            var current=entries.stream().filter(r->str(r,"id").equals(str(popupRow,"id"))).findFirst();
            if(current.isPresent()){popupRow=current.get();showSocialMenu();}else popupRow=null;
        }
    }
    private void openSocialAttachment(JsonObject row){
        String file=str(row,"asset");if(file.isEmpty())return;
        if(str(row,"type").equals("voice"))Media.play(this,file);
        else{
            if(page.equals("Conversation"))rememberThreadPosition();
            selectedType=str(row,"type");showPicture(file,true);
        }
    }
    private void showSocialMenu(){
        var row=popupRow;
        if(reactionMenu){showReactionMenu(row);return;}
        String file=str(row,"asset"),text=str(row,"text");
        var options=new LinkedHashMap<String,Runnable>();
        options.put("Reply",()->quickAction("Reply",row));
        if(!str(row,"id").isBlank())options.put("React",()->{popupRow=row;reactionMenu=true;drawControls();});
        if(!text.isBlank())options.put("Copy text",()->quickAction("Copy",row));
        if(!MessageLinks.find(text).isEmpty())options.put("Open link",()->quickAction("Link",row));
        if(!file.isBlank())options.put(str(row,"type").equals("voice")?"Play clip":"Open attachment",()->openSocialAttachment(row));
        options.put("Message details",()->choose(row));
        if(str(row,"author").equals(minecraft.player.getStringUUID())){
            options.put("Edit message",()->{
                rememberThreadPosition();editId=str(row,"id");editOriginal=text;editTeam=expectedTeam;
                form("edit_message","Edit message",text);
            });
            options.put("Delete message",()->confirmMessageDelete(str(row,"id")));
        }
        int rowHeight=Math.clamp((h-56)/options.size(),12,17);
        popupX=Math.clamp(popupX,x+8,Math.max(x+8,x+w-103));popupY=Math.clamp(popupY,y+31,Math.max(y+31,y+h-22-options.size()*rowHeight));
        for(var child:children())if(child instanceof AbstractWidget widget)widget.active=false;
        int dy=popupY;
        for(var option:options.entrySet()){
            Runnable action=()->{
                popupRow=null;drawControls();option.getValue().run();
            };
            Button control=hud()?ChatHudStyle.control(option.getKey(),popupX,dy,94,rowHeight,null,false,false,action):
                new DuOsButton(popupX,dy,94,rowHeight,option.getKey(),DuOsButton.Style.NORMAL,action);
            popupButtons.add(addRenderableWidget(control));dy+=rowHeight;
        }
        setFocused(popupButtons.getFirst());
    }
    private void showReactionMenu(JsonObject row){
        int tile=Math.min(36,(w-18)/3);
        popupX=Math.clamp(popupX,x+8,x+w-8-tile*3);
        popupY=Math.clamp(popupY,y+31,Math.max(y+31,y+h-79));
        for(var child:children())if(child instanceof AbstractWidget widget)widget.active=false;
        int i=0;
        var counts=MessageReactions.values(row);
        for(var code:StandardEmoji.QUICK){
            var value=MessageReactions.value(counts,StandardEmoji.get(code));
            var button=MessageReactions.choice(value,popupX+i%3*tile,popupY+i/3*19,tile,18,handset(),()->{
                popupRow=null;drawControls();react(row,value);
            });
            popupButtons.add(addRenderableWidget(button));i++;
        }
        popupButtons.add(addRenderableWidget(ChatHudStyle.control("More emoji",popupX,popupY+38,tile*3,17,null,false,false,()->openAllReactions(row,false))));
        setFocused(popupButtons.getFirst());
    }
    private void openAllReactions(JsonObject row,boolean onMessage){
        popupRow=null;drawControls();minecraft.setScreen(new MessageReactionPicker(this,row,onMessage));
    }
    JsonObject reactionRow(String id){
        if(staleTeam())return null;
        for(var row:entries)if(id.equals(str(row,"id")))return row;
        return null;
    }
    void react(JsonObject row,MessageReactions.Value value){
        String id=str(row,"id");
        if(staleTeam() || id.isBlank() || loading)return;
        var q=params("thread",thread,"message",id,"emoji",value.kind().unicode(),"op",UUID.randomUUID().toString());
        q.addProperty("active",!value.mine());if(thread.equals("team"))q.addProperty("teamContext",expectedTeam);
        call("react",q,result->{
            if(!id.equals(str(result,"message")) || !result.has("reactions"))return;
            if(updateReactions(id,result))drawControls();
            if(watchingLatest())refresh();else nextOlderRefresh=0;
        });
    }
    private boolean updateReactions(String id,JsonObject result){
        var counts=result.getAsJsonArray("reactions");
        if(hud())PassiveChat.reactions(id,counts);
        for(var row:entries)if(id.equals(str(row,"id")) && !counts.equals(row.get("reactions"))){
            row.add("reactions",counts);return true;
        }
        return false;
    }
    private void groupIconGrid(){
        top=36;int cols=Math.max(2,(w-20)/26);
        var cells=new PhoneViewport.Cell[groupIcons.size()];
        for(int i=0;i<cells.length;i++)cells[i]=new PhoneViewport.Cell(2+i%cols*26,i/cols*26,24);
        startViewport(h-top-22,false,cells,i->{
            String id=groupIcons.get(i);var stack=SocialControl.stack(id);
            String label=id.isEmpty()?"Default group icon":stack.getHoverName().getString();
            return new SocialControl(0,0,24,24,label,SocialControl.Icon.GROUP,
                id,id.equals(groupIcon),()->call("group_icon",params("thread",thread,"block",id),r->{
                    groupIcon=str(r,"groupIcon");go("Members");
                }));
        });
    }
    private void commandEdited(String text){
        if(text.startsWith("/")){
            commandText=text;
            if(commandBar==null)commandBar=new SlateCommandBar(this,field);
            commandBar.changed();
        }else{
            if(commandBar!=null)commandBar.suggestions.hide();
            commandBar=null;commandText=null;remember();
        }
    }
    private void commands(){
        if(field==null || !field.canConsumeInput() && thread.equals("global") && pendingGlobal!=null){
            minecraft.setScreen(new SystemChatScreen(thread,"/"));return;
        }
        remember();field.setValue("/");setFocused(field);
    }
    private void emoji(){
        if(field==null)return;
        int at=field.getCursorPosition();String original=field.getValue();
        if(page.equals("Form"))formValue=original;
        minecraft.setScreen(new ChatEmojiPicker(this,original,at,code->{
            if(field==null || staleTeam())return;
            setFocused(field);field.setValue(original);field.moveCursorTo(Math.min(at,original.length()),false);field.insertText(code);remember();
        }));
    }
    @Override public void removed() {
        homeAnimation=null;releaseHomePlayer();remember();releasePicture();thumbs.clear();homePhoto.removed();
        generation++;loading=false;reading=false;started=false;
    }
    private void releaseHomePlayer() {
        if(homePlayer!=null){homePlayer.releaseSprite();homePlayer=null;}
    }
    private void releasePicture() {
        if(picture!=null) {Handset.mc.getTextureManager().release(picture); picture=null;}
    }
    private void go(String next) {
        next=routePage(next);
        if(!next.equals("Home")){homeAnimation=null;releaseHomePlayer();}
        socialRefresh=false;popupRow=null;popupButtons.clear();
        if(next.equals("Home")){storyQuery="";storySearchText="";}
        if(!next.equals("Quack"))searchAt=0;
        remember(); releasePicture();
        boolean keepPickerImage=next.equals("Conversation") && (page.equals("Gallery")||page.equals("Stickers")||page.equals("Photo"));
        thumbs.clearExcept(keepPickerImage?attached:"");generation++;loading=false;reading=false;readError=false;detailLine=0;
        if(next.equals("Home") || next.equals("Conversation") || next.equals("Quack"))gallerySource=null;
        if(next.equals("Conversation")){hadHistory=false;latest="";}
        page=next;field=null;latestPage();entries=List.of();data=new JsonObject();status="";
        if(restoreThread && page.equals("Conversation") && returnPosition!=null && thread.equals(returnPosition.thread())){
            before=returnPosition.cursor();pages.addAll(returnPosition.earlier());first=returnPosition.first();
            anchorId=returnPosition.anchor();anchorOffset=returnPosition.offset();pageImpulse=0;
        }
        restoreThread=false;
        drawControls(); refresh();
    }
    private void refresh() {
        var read=prepareRead();
        if(read!=null)read.send(Handset::request);
    }
    PhonePoll.Read pollHistory(){
        if(!watchingLatest())return pollOlderReactions();
        lastCombinedPoll=System.nanoTime();
        return prepareRead();
    }
    /** Recheck one visible page at a slower cadence while the player reads older messages. */
    private PhonePoll.Read pollOlderReactions(){
        long now=System.nanoTime();
        if(!page.equals("Conversation") || entries.isEmpty() || reading || loading || staleTeam() || pageDirection!=0 || now<nextOlderRefresh)return null;
        int index=first;
        if(viewport!=null && viewport.anchor()!=null)index=viewport.anchor().index();
        if(index<0 || index>=entries.size() || !entries.get(index).has("seq"))return null;
        JsonObject anchor=entries.get(index);String message=str(anchor,"id");
        var q=params("thread",thread);q.addProperty("before",anchor.get("seq").getAsLong()+1);
        int view=generation;String team=currentTeam;
        reading=true;nextOlderRefresh=now+5_000_000_000L;
        return new PhonePoll.Read("history",q,r->{
            if(view!=generation || visible(Handset.mc.screen)!=this)return;
            reading=false;
            if(r.has("error")){
                if(!transientRead(str(r,"error")))go("Conversation");
                return;
            }
            if(thread.equals("team") && !team.equals(str(r,"teamContext"))){go("Conversation");return;}
            if(!r.has("messages"))return;
            boolean changed=false,found=false;
            for(var item:r.getAsJsonArray("messages")){
                var row=item.getAsJsonObject();String id=str(row,"id");
                found|=message.equals(id);
                if(row.has("reactions"))changed|=updateReactions(id,row);
            }
            if(!found){go("Conversation");return;}
            if(changed)drawControls();
        });
    }
    private boolean watchingLatest(){
        return !loading && page.equals("Conversation") && before==0 && first==0 && (hud() || motion.atStart()) && pageDirection==0;
    }
    private PhonePoll.Read prepareRead() {
        String action=switch(page) {
            case "Home","Contacts","Add member","Messages" -> "home";
            case "New chat" -> "recipients";
            case "Gallery" -> "gallery"; case "Stickers" -> "stickers"; case "Quack" -> "feed"; case "Mentions" -> "quack_tags";
            case "Conversation" -> "history"; case "Members" -> "members"; case "Story" -> "story_comments"; default -> "";
        };
        if(action.isEmpty() || reading)return null;
        if(action.equals("home")){socialRefresh=false;nextSocialRefresh=System.nanoTime()+15_000_000_000L;}
        var q=params("thread",thread); if(before>0) q.addProperty("before",before);
        if(action.equals("quack_tags")){socialRefresh=false;q.addProperty("limit",25);}
        if(action.equals("recipients")){
            nextSocialRefresh=System.nanoTime()+8_000_000_000L;
            if(data.has("revision"))q.addProperty("revision",str(data,"revision"));
        }
        if(action.equals("feed") && !storyQuery.isEmpty())q.addProperty("query",storyQuery);
        if(action.equals("story_comments")){
            q.addProperty("id",str(selectedStory,"id"));nextCommentsRefresh=System.nanoTime()+10_000_000_000L;
        }
        if(action.equals("history") && thread.equals("global")){
            q.addProperty("watchDraft",true);
            if(pendingGlobal!=null)q.addProperty("awaiting",str(pendingGlobal,"id"));
        }
        if(action.equals("history") && pageDirection==0 && before==0 && data.has("messages")){
            q.addProperty("latestSeq",entries.isEmpty()?0:entries.getFirst().get("seq").getAsLong());
            q.addProperty("teamContext",str(data,"teamContext"));
            if(data.has("globalRevision"))q.addProperty("globalRevision",data.get("globalRevision").getAsLong());
            if(data.has("threadRevision"))q.addProperty("threadRevision",data.get("threadRevision").getAsLong());
        }
        int view=generation;
        reading=true;
        return new PhonePoll.Read(action,q,r->{
            if(view!=generation || visible(Handset.mc.screen)!=this)return;
            reading=false;
            if(r.has("error")){
                if(action.equals("story_comments") && str(r,"error").equals("Post unavailable")){
                    go("Quack");status="Post unavailable";return;
                }
                if(pageDirection!=0){before=pageOrigin;pageDirection=0;}
                if(page.equals("Conversation") && !entries.isEmpty() && !transientRead(str(r,"error"))){
                    entries=List.of();data=new JsonObject();thumbs.clear();drawControls();
                }
                if(page.equals("New chat") && data.has("revision")){
                    // A stale list should not keep advertising players as online during an outage.
                    entries=entries.stream().filter(row->!str(row,"number").isEmpty()).toList();
                    for(var row:entries)row.addProperty("online",0);
                    data.remove("revision");drawControls();
                }
                readError=true;status=str(r,"error");return;
            }
            if(readError){status="";readError=false;}
            if(action.equals("home"))Handset.quackUpdate(r,false);
            if(r.has("globalDraft")) updateGlobalDraft(q,r);
            boolean chromeChanged=false;
            if(action.equals("history") && !hud()){
                boolean muted=r.has("muted") && r.get("muted").getAsBoolean();
                String icon=str(r,"groupIcon");
                chromeChanged=threadMuted!=muted || !icon.equals(groupIcon);
                threadMuted=muted;groupIcon=icon;
            }
            if(r.has("unchanged")){if(chromeChanged)drawControls();return;}
            if(action.equals("history") && thread.equals("team") && r.has("teamContext"))
                teamChanged(str(r,"teamContext"),str(r,"teamName"));
            boolean firstLoad=data.isEmpty();
            String list=switch(page){
                case "Contacts","Add member"->"contacts";case "New chat"->"recipients";case "Messages"->"threads";case "Gallery","Stickers"->"assets";
                case "Conversation"->"messages";case "Quack"->"posts";case "Mentions"->"rows";case "Story"->"comments";case "Members"->"members";default->"";
            };
            var updated=new ArrayList<JsonObject>();
            if(!list.isEmpty() && r.has(list)) for(var item:r.getAsJsonArray(list)) updated.add(item.getAsJsonObject());
            if(action.equals("quack_tags")){
                for(var row:updated)row.addProperty("id",str(row,"seq"));
            }
            if(action.equals("story_comments")){
                if(checkStoryTags){
                    checkStoryTags=false;
                    Handset.request("read_quack_tags",params("story",str(selectedStory,"id")),result->{
                        if(result.has("error")){if(view==generation)checkStoryTags=true;return;}
                        Handset.quackUpdate(result,false);
                    });
                }
                selectedStory.add("commentCount",r.get("count"));
                if(before==0){
                    selectedStory.addProperty("latestComment",updated.isEmpty()?"":str(updated.getFirst(),"text"));
                    selectedStory.addProperty("latestCommentBy",updated.isEmpty()?"":str(updated.getFirst(),"name"));
                }
            }
            if(page.equals("Add member"))updated.removeIf(person->currentGroupMembers.contains(str(person,"id")));
            boolean turning=pageDirection!=0;
            if(turning){
                if(pageDirection>0 && updated.isEmpty()){
                    knownEnd=before;before=pageOrigin;pageDirection=0;drawControls();return;
                }
                var anchor=viewport==null?null:viewport.anchor();
                if(anchor!=null && anchor.index()<entries.size()){
                    anchorId=str(entries.get(anchor.index()),"id");anchorOffset=anchor.pixelsFromStart();
                }
                var next=new ListPage(before,updated);
                if(pageDirection>0){
                    windowPages.addLast(next);
                    if(windowPages.size()>3){var evicted=windowPages.removeFirst();pages.push(evicted.cursor());rowsBeforeWindow+=evicted.rows().size();}
                }else{
                    pages.pop();windowPages.addFirst(next);rowsBeforeWindow=Math.max(0,rowsBeforeWindow-next.rows().size());
                    if(windowPages.size()>3)windowPages.removeLast();
                }
                before=windowPages.getFirst().cursor();pageDirection=0;firstLoad=true;
                updated=new ArrayList<>();
                for(var slice:windowPages)updated.addAll(slice.rows());
            }else if(!hud() && Set.of("history","gallery","stickers","feed","quack_tags","story_comments").contains(action)){
                windowPages.clear();windowPages.add(new ListPage(before,updated));
                if(before==0){pages.clear();rowsBeforeWindow=0;}
            }
            remember();data=r;
            boolean changed=!entries.equals(updated);
            entries=updated; if(!hud() || !page.equals("Conversation"))first=Math.min(first,Math.max(entries.size()-1,0));
            if(changed && thread.equals("team") && action.equals("history"))
                for(var row:updated)if(row.has("reactions"))PassiveChat.reactions(str(row,"id"),row.getAsJsonArray("reactions"));
            if(r.has("number")) Handset.myNumber=r.get("number").getAsString();
            if(changed || chromeChanged || firstLoad || (!page.equals("Conversation") && !page.equals("Messages")))drawControls();
            if(!turning && page.equals("Conversation") && before==0 && minecraft.player!=null){
                long revision=r.has("threadRevision")?r.get("threadRevision").getAsLong():0;
                Handset.privateReads.displayed(thread,minecraft.player.getUUID(),entries,revision);
            }
            if(!turning && page.equals("Conversation") && before==0 && !entries.isEmpty()){
                JsonObject recent=entries.getFirst();
                String id=str(recent,"id");
                if(!id.equals(latest)){
                    if(hadHistory && !hud() && !threadMuted && !Handset.silent && minecraft.player!=null && !str(recent,"author").equals(minecraft.player.getUUID().toString())
                            && PhoneRow.mentionsReader(str(recent,"text")))
                        PhoneSounds.notifyMessage();
                    latest=id;
                }
                hadHistory=true;
            }
        });
    }
    private void drawControls() {
        boolean refocusPlayer=homePlayer!=null && getFocused()==homePlayer;
        boolean searchFocus=storySearch!=null && storySearch.isFocused();
        int searchCursor=searchFocus?storySearch.getCursorPosition():0;
        storySearch=null;
        boolean focus=field!=null && field.isFocused();
        int cursor=field==null?-1:field.getCursorPosition();
        int selection=field instanceof ParagraphField p?p.selection():cursor;
        remember();clearWidgets();viewport=null;scrollNewer=scrollOlder=null;field=null;commandBar=null;headerTools=0;popupButtons.clear();
        if(!hud())
            addRenderableWidget(new DuOsButton(x+w/2-12,y+h-16,24,12,"Home",DuOsButton.Style.HOME,()->{listMode="";go("Home");}));
        if(!page.equals("Home") && !(hud() && page.equals("Conversation"))) button("<",7,8,page.equals("Settings")?17:19,this::back);
        if(page.equals("Home")) {
            homeLayout=HomeLayout.fit(w,h,AppTile.App.values().length);
            var player=homeLayout.player();
            if(homeAnimation==null){
                homeAnimation=PlayerPose.drawAfter(lastHomeAnimation);
                lastHomeAnimation=homeAnimation;
            }
            if(homePlayer==null || homePlayer.getWidth()!=player.width() || homePlayer.getHeight()!=player.height()){
                releaseHomePlayer();
                homePlayer=new PlayerPreview(x+player.left(),y+player.top(),player.width(),player.height(),homeAnimation);
            }
            else homePlayer.setPosition(x+player.left(),y+player.top());
            addRenderableWidget(homePlayer);
            if(refocusPlayer)setFocused(homePlayer);
            int unread=0;
            if(data.has("threads"))for(var item:data.getAsJsonArray("threads"))unread+=item.getAsJsonObject().get("unread").getAsInt();
            int i=0; for(var app:AppTile.App.values()){
                int left=x+homeLayout.tileX(i),top=y+homeLayout.tileY(i++);
                addRenderableWidget(new AppTile(left,top,homeLayout.cellWidth()-2,homeLayout.tileHeight(),app,app==AppTile.App.STORIES?Handset.quackUnread:unread,()->{
                    listMode="";
                    if(app==AppTile.App.CAMERA)Media.capture(this);
                    else if(app==AppTile.App.HATS)Handset.openHats(this);
                    else if(app==AppTile.App.PAYBRO)PaybroScreen.open(this);
                    else if(app==AppTile.App.ID)IdentityScreen.open(this);
                    else go(app.label);
                }));
            }
            toolbar(Handset.silent?"Silent · Enable sound":"Sound on · Silence phone",0,()->{Handset.toggleSilent();drawControls();});
        } else if(page.equals("Form")) {
            input(formHint,65,formAction.equals("edit_message") || formAction.equals("send")?512:formAction.equals("post")?280:formAction.equals("edit_contact")?40:formAction.equals("contact")?128:100,formValue);
            setInitialFocus(field);
            if(formAction.equals("post")){
                field.setHint(Component.literal("Caption · @tag"));
                field.setTooltip(Tooltip.create(Component.literal(TAG_HINT)));
                int half=(w-22)/2;
                button("Emoji",10,90,half,this::emoji);button("Confirm",12+half,90,w-22-half,this::submitForm);
            }else if(formAction.equals("contact")){
                var alias=new EditBox(font,x+10,y+87,w-20,17,Component.literal("Optional nickname"));
                alias.setMaxLength(40);alias.setHint(Component.literal("Optional nickname"));alias.setValue(contactAliasValue);
                alias.setResponder(value->contactAliasValue=value);
                addRenderableWidget(alias);
                button("Confirm",10,109,w-20,this::submitForm);
            }else button("Confirm",10,90,w-20,this::submitForm);
        } else if(page.equals("Contact")){
            toolbar("View ID",0,this::openContactId);
            int row=Math.clamp((h-88)/3,17,30);
            contactAction("Message",0,row,()->openContact(false));
            contactAction("Call",1,row,()->openContact(true));
            contactAction("Edit nickname",2,row,()->form("edit_contact","Nickname",contactName));
        } else if(page.equals("Photo")) {
            if(draftPhoto)return;
            int slot=0;
            toolbar("Save",slot++,()->call("save",params("asset",asset),r->status="Saved"));
            if(!selectedType.equals("sticker")){
                toolbar("Crop sticker",slot++,()->{pickingCrop=true;status="Drag across the photo to crop";});
                toolbar("Post",slot++,()->form("post","Caption"));
            }
            if(photoBack.equals("Gallery")||photoBack.equals("Stickers"))
                toolbar("Remove",slot,()->call("unsave",params("asset",asset),r->go(photoBack)));
        } else if(page.equals("Group icon")) {
            groupIconGrid();
        } else if(page.equals("Message")) {
            int half=(w-23)/2;
            if(ownMessage)button("Delete message",10,h-83,w-20,()->confirmMessageDelete(selectedId));
            button("Reply",10,h-62,half,()->{reply=selectedId;replyPreview=replyLabel(selectedText,selectedType,selectedDuration);go("Conversation");});
            button("Copy text",13+half,h-62,half,()->{minecraft.keyboardHandler.setClipboard(selectedText);status="Copied";});
            var links=MessageLinks.find(selectedText);
            if(!links.isEmpty())button(links.size()==1?"Open link":"Open links ("+links.size()+")",10,h-40,half,()->MessageLinks.open(this,selectedText));
            if(!asset.isEmpty())button(selectedType.equals("voice")?"Play clip":"Open attachment",13+half,h-40,half,()->{
                if(selectedType.equals("voice")) Media.play(this,asset);else showPicture(asset,true);
            });
        } else if(page.equals("Story")) {
            storyDetail(focus,cursor,selection);
        } else if(page.equals("Delete comment")){
            bottomAction("Confirm delete",()->{
                var q=params("id",str(selectedStory,"id"),"comment",str(selectedComment,"id"),"op",deleteCommentOp);
                call("delete_story_comment",q,r->openStory());
            });
        } else if(page.equals("Settings")){
            settingsState=Voice.settingsState();
            Voice.controls(this);
            setting("Ringtone · "+PhoneSounds.selected().label(),2,SettingTile.Icon.BELLS,false,false,()->minecraft.setScreen(new TonePicker(this)));
            setting(Handset.silent?"Silent mode · On":"Silent mode · Off",3,SettingTile.Icon.RING,Handset.silent,Handset.silent,()->{Handset.toggleSilent();drawControls();});
            boolean effects=PhonePreferences.EFFECTS.get();
            setting(effects?"Phone effects · On":"Phone effects · Off",4,SettingTile.Icon.SPEAKER,effects,!effects,()->{
                PhonePreferences.EFFECTS.set(!effects);PhonePreferences.SPEC.save();drawControls();
            });
            setting("Phone appearance",5,SettingTile.Icon.PALETTE,false,false,()->minecraft.setScreen(new PhoneColors(this)));
        } else if(page.equals("Calls")){
            socialTabs();
            if(Calls.active()){
                Calls.controls(this);
                
            }else{
                socialAction("Call a number","Dial",SocialControl.Icon.CALL,0,2,()->form("call_number","Three-digit phone number"));
                socialAction("Contacts","Contacts",SocialControl.Icon.CONTACTS,1,2,()->go("Contacts"));
            }
        } else if(page.equals("Participants")){
            top=33;var people=List.copyOf(Calls.members());var cells=new PhoneViewport.Cell[people.size()];
            for(int i=0;i<cells.length;i++)cells[i]=new PhoneViewport.Cell(2,i*30,27);
            startViewport(h-top-22,false,cells,i->{
                var p=people.get(i);var row=params("id",p.uuid().toString(),"title",p.name(),"name",p.name(),
                    "state",p.label());
                return new DuOsEntry(0,0,w-20,27,"Participants",p.name(),row,thumbs,()->{participant=p;go("Participant");},GalleryTool.Surface.PHONE);
            });
        } else if(page.equals("Participant") && participant!=null){
            boolean present=Calls.members().stream().anyMatch(p->p.joined() && p.uuid().equals(participant.uuid()));
            if(present && !participant.uuid().equals(minecraft.player.getUUID())){
                int half=(w-23)/2;
                button("− Volume",10,95,half,()->{Voice.changeVolume(participant.uuid(),-10);drawControls();});
                button("+ Volume",13+half,95,half,()->{Voice.changeVolume(participant.uuid(),10);drawControls();});
            }
            voiceButton("Call controls",121,()->go("Calls"));
        }
        else {
            top=35;
            switch(page) {
                case "Messages" -> {socialTabs();
                    socialAction("New chat","",SocialControl.Icon.NEW_CHAT,0,2,()->{pickerNumber="";go("New chat");});
                    socialAction("New group","",SocialControl.Icon.NEW_GROUP,1,2,()->form("group","Group name"));
                    top=65;}
                case "Contacts" -> {toolbar("Add contact",0,()->{contactAliasValue="";form("contact","Player name or number");});
                    toolbar("My ID",1,()->IdentityScreen.open(this));
                    bottomAction("Cards ("+Handset.cards.size()+")",()->go("Cards"));top=34;}
                case "Cards" -> {
                    if(Handset.cards.isEmpty())status="Right-click a player with your phone to offer a card";
                    else {
                        var card=Handset.cards.getFirst();selectedText=card.name()+" · "+card.number();
                        button("Save "+card.name(),8,60,w-16,()->call("contact",params("number",card.number()),
                                r->{Handset.cards.remove(card);go("Contacts");}));
                        button("Decline",8,81,w-16,()->{Handset.cards.remove(card);go("Cards");});
                    }
                }
                case "Gallery","Stickers" -> galleryControls();
                case "Quack" -> {
                    toolbar("Camera",0,()->CameraScreen.openStories(this));
                    toolbar("Mentions"+(Handset.quackUnread>0?" ("+Handset.quackUnread+")":""),1,()->go("Mentions"));
                    bottomAction("New post",this::storyGallery);
                    var hint=Component.literal("Search or #hashtag");
                    storySearch=new EditBox(font,x+10,y+32,w-20,17,hint);
                    storySearch.setMaxLength(80);storySearch.setHint(hint);storySearch.setValue(storySearchText);
                    storySearch.setResponder(value->{storySearchText=value;searchAt=System.nanoTime()+250_000_000L;});
                    addRenderableWidget(storySearch);
                    if(searchFocus){setFocused(storySearch);storySearch.setCursorPosition(Math.min(searchCursor,storySearchText.length()));}
                    top=54;
                }
                case "Conversation" -> {
                    if(hud()){
                        ChatHudStyle.tabs(this::addRenderableWidget,height,thread,()->chat("global"),
                            ()->minecraft.setScreen(new SystemChatScreen(thread)),()->chat("team"),this::commands);
                        top=3;
                    }
                    if(staleTeam()){
                        status="Draft for "+teamDrafts.label(expectedTeam);
                        int row=67;
                        if(!currentTeam.isEmpty()){
                            button("Use "+teamDrafts.label(currentTeam),10,row,w-20,()->retargetTeam(false,false));row+=22;
                            if(teamDrafts.get(expectedTeam).hasContent() && !teamDrafts.get(currentTeam).hasContent()){
                                button("Move draft to "+teamDrafts.label(currentTeam),10,row,w-20,()->retargetTeam(true,false));row+=22;
                            }
                        }
                        button("Discard previous draft",10,row,w-20,()->retargetTeam(false,true));return;
                    }
                    if(thread.equals("team") && expectedTeam.isEmpty()){
                        status="Join a team to send here";return;
                    }
                    composer(focus,cursor);
                    if(focus && selection>=0 && field!=null)field.setHighlightPos(selection);
                    if(!hud()){drawSocialRows();return;}
                }
                case "Add member","New chat" -> {
                    boolean group=page.equals("Add member");
                    field=new EditBox(font,x+10,y+46,w-56,17,Component.literal("Three-digit phone number"));
                    field.setMaxLength(3);field.setFilter(v->v.matches("[0-9]{0,3}"));field.setHint(Component.literal("000"));
                    var submit=addRenderableWidget(new DuOsButton(x+w-43,y+46,33,17,group?"Add":"Chat",DuOsButton.Style.PRIMARY,this::submitPickerNumber));
                    field.setValue(pickerNumber);submit.active=pickerNumber.length()==3;
                    field.setResponder(v->{pickerNumber=v;submit.active=v.length()==3;status="";});
                    addRenderableWidget(field);
                    if(focus || entries.isEmpty()){setFocused(field);if(cursor>=0)field.moveCursorTo(Math.min(cursor,pickerNumber.length()),false);}
                    top=group?81:68;
                }
                case "Members" -> {
                    if(data.has("canManage") && data.get("canManage").getAsBoolean()){
                        memberAction("Add",0,this::openMemberPicker);
                        memberAction("Remove",1,()->form("remove","Phone number"));
                        memberAction("Rename",2,()->form("rename","Group name"));
                        memberAction("Call",3,()->Voice.call(this,thread));
                        if(data.has("groupIcons")){
                            button("Group icon",8,53,w-16,()->{
                                var icons=new ArrayList<String>();icons.add("");
                                for(var item:data.getAsJsonArray("groupIcons"))icons.add(item.getAsString());
                                groupIcons=icons;go("Group icon");
                            });
                            top=76;
                        }else top=55;
                    }else memberAction("Call",0,()->Voice.call(this,thread));
                    if(!data.has("canManage") || !data.get("canManage").getAsBoolean())top=55;
                }
            }
            if(page.equals("Gallery") || page.equals("Stickers") || !hud() && Set.of("Quack","Mentions","Messages","Contacts","Members","Add member","New chat").contains(page)){
                drawAppEntries();return;
            }
            visible=0;
            boolean conversation=page.equals("Conversation");
            int bottom=conversation?(hud()?h-39:h-43)-attachmentSpace():h-40;
            int pos=conversation?bottom:top;
            var timeline=conversation?PassiveChat.transcript(thread,entries,before,chatPageUpper.getOrDefault(before,Long.MAX_VALUE),w,Math.max(1,(bottom-top)/font.lineHeight)):List.<PassiveChat.Line>of();
            int entryCount=conversation?timeline.size():entries.size();drawnEntries=entryCount;
            first=Math.clamp(first,0,Math.max(0,entryCount-1));
            int end=entryCount;
            if(conversation){
                int used=0;end=first;
                while(end<entryCount){
                    var line=timeline.get(end);
                    boolean joinsNewer=end>first && line.groups(timeline.get(end-1));
                    int next=line.row()==null?line.text().size()*font.lineHeight:messageHeight(line.row(),joinsNewer);
                    if(used+next>bottom-top)break;
                    used+=next;end++;
                }
            }
            for(int i=first;i<end;i++){
                var line=conversation?timeline.get(i):null;
                if(line!=null && line.row()==null){
                    int size=line.text().size()*font.lineHeight;
                    addRenderableWidget(new NativeChatRow(x+2,y+pos-size,w-4,line.component(),line.text()));
                    pos-=size;visible++;continue;
                }
                JsonObject row=conversation?line.row():entries.get(i);
                boolean grouped=conversation && i+1<end && line.groups(timeline.get(i+1));
                int size=conversation?messageHeight(row,grouped):switch(page){case "Gallery","Stickers","Quack"->37;default->20;};
                if(conversation && pos-size<top || !conversation && pos+size>bottom)break;
                int dy=conversation?pos-size:pos;
                int inset=hud() && conversation?2:8;
                var widget=new PhoneRow(x+inset,y+dy,w-2*inset,size,page,label(row),row,grouped,thumbs,()->{
                    if(conversation && !str(row,"asset").isBlank())openSocialAttachment(row);else choose(row);
                },
                        hud() && conversation ? action->quickAction(action,row) : null);
                if(hud() && conversation){
                    widget.setContext((mx,my)->{reactionMenu=false;popupRow=row;popupX=mx.intValue();popupY=my.intValue();drawControls();});
                    widget.setReactionHandler(value->react(row,value),()->openAllReactions(row,true));
                }
                addRenderableWidget(widget);
                pos+=conversation?-size:size;
                visible++;
            }
            if(conversation){
                transcriptHeight=visible==0?0:Math.min(h-37-attachmentSpace(),bottom-pos+5);
                if(attachmentSpace()>0)attachmentControls(y+bottom+2);
                if(popupRow!=null){
                    var current=timeline.stream().map(PassiveChat.Line::row).filter(Objects::nonNull).filter(r->str(r,"id").equals(str(popupRow,"id"))).findFirst();
                    if(current.isPresent()){popupRow=current.get();showSocialMenu();}else popupRow=null;
                }
            }
            if(!conversation && (entries.size()>visible || before>0 || first>0)) {
                int row=page.equals("Conversation")?h-99:h-36;
                button("‹ Newer",8,row,(w-19)/2,()->scroll(false));
                button("Older ›",w/2+1,row,(w-19)/2,()->scroll(true));
            }
        }
    }
    private void drawAppEntries(){
        boolean tiles=page.equals("Gallery") || page.equals("Stickers");
        int cols=tiles?3:1;
        int cellWidth=(w-20-(cols-1)*3)/cols;
        boolean footer=page.equals("Contacts") || page.equals("Quack") || page.equals("Gallery");
        int space=Math.max(1,h-top-(footer?50:tiles?22:39));
        int cellHeight=tiles?Math.min(page.equals("Gallery")?cellWidth*3/4:cellWidth+12,space):page.equals("Quack")?Math.clamp(space/2-2,66,95):28;
        if(!hud()){
            var cells=new PhoneViewport.Cell[entries.size()];
            for(int i=0;i<cells.length;i++){int slot=i+rowsBeforeWindow%cols;cells[i]=new PhoneViewport.Cell(2+slot%cols*(cellWidth+3),slot/cols*(cellHeight+3),cellHeight);}
            startViewport(space,false,cells,i->{
                var row=entries.get(i);return new DuOsEntry(0,0,cellWidth,cellHeight,page.equals("Add member")?"Contacts":page,label(row),row,thumbs,()->choose(row),GalleryTool.Surface.PHONE);
            });
            if(!motion.atEnd() || !motion.atStart() || !pages.isEmpty() || moreServerRows()){
                if(tiles){
                    scrollNewer=galleryTool("‹ Newer",w-50,19,false,false,()->scroll(false));
                    scrollOlder=galleryTool("Older ›",w-29,19,false,false,()->scroll(true));
                }else if(!footer){
                    int bw=(w-19)/2;
                    scrollNewer=addRenderableWidget(new DuOsButton(x+8,y+h-36,bw,17,page.equals("New chat")?"Up":"‹ Newer",DuOsButton.Style.QUIET,()->scroll(false)));
                    scrollOlder=addRenderableWidget(new DuOsButton(x+w/2+1,y+h-36,bw,17,page.equals("New chat")?"Down":"Older ›",DuOsButton.Style.QUIET,()->scroll(true)));
                }
                scrollButtons();
            }
            return;
        }
        int rows=Math.max(1,(space+3)/(cellHeight+3));
        visible=Math.min(Math.max(0,entries.size()-first),rows*cols);
        for(int i=0;i<visible;i++){
            var row=entries.get(first+i);
            addRenderableWidget(new DuOsEntry(x+10+(i%cols)*(cellWidth+3),y+top+(i/cols)*(cellHeight+3),cellWidth,cellHeight,
                    page,label(row),row,thumbs,()->choose(row),hud()?GalleryTool.Surface.CHAT:GalleryTool.Surface.PHONE));
        }
        if(entries.size()>visible || before>0 || first>0){
            if(tiles){
                galleryTool("‹ Newer",w-50,19,false,false,()->scroll(false)).active=first>0 || before>0;
                galleryTool("Older ›",w-29,19,false,false,()->scroll(true)).active=first+visible<entries.size() || entries.size()==25;
            }else{
                button("‹ Newer",8,h-36,(w-19)/2,()->scroll(false));
                button("Older ›",w/2+1,h-36,(w-19)/2,()->scroll(true));
            }
        }
    }
    private void galleryControls(){
        boolean photos=page.equals("Gallery");
        boolean photoOnly=listMode.equals("post");
        if(!photoOnly){
            boolean labels=hud();
            galleryTool("Photos",8,labels?56:17,photos,labels,()->{if(!photos)go("Gallery");});
            galleryTool("Stickers",labels?66:28,labels?62:17,!photos,labels,()->{if(photos)go("Stickers");});
        }
        if(photos){
            bottomAction("Import",()->Media.pick(this));
            toolbar("Capture",0,()->Media.capture(this));
        }
        top=54;
    }
    private int attachmentSpace(){
        return attached.isEmpty() || staleTeam() || pendingGlobal!=null && thread.equals("global") && str(pendingGlobal,"type").equals("voice")?0:37;
    }
    private void attachmentControls(int trayY){
        boolean named=attached.equals(namedAttachment),locked=thread.equals("global") && pendingGlobal!=null;
        int left=x+(hud()?2:8),wid=w-(hud()?4:16);
        addRenderableWidget(new AttachmentPreview(left,trayY,wid-(locked?0:48),attached,named?attachmentKind:"",named?attachmentName:"",thumbs,()->{
            var thumb=thumbs.get(attached);
            selectedType=named?attachmentKind:thumb==null?"":thumb.kind();showPicture(attached);
        }));
        if(!locked)addRenderableWidget(ChatHudStyle.control("Remove",left+wid-46,trayY,46,34,null,false,false,()->{
            attached="";remember();drawControls();
        })).setTooltip(Tooltip.create(Component.literal("Remove attachment")));
    }
    private GalleryTool galleryTool(String label,int left,int width,boolean selected,boolean showLabel,Runnable action){
        return addRenderableWidget(new GalleryTool(x+left,y+32,width,label,hud()?GalleryTool.Surface.CHAT:GalleryTool.Surface.PHONE,selected,showLabel,action));
    }
    private int messageHeight(JsonObject row,boolean grouped){
        boolean image=!str(row,"asset").isEmpty() && !str(row,"type").equals("voice");
        int quote=str(row,"reply").isEmpty()?0:10;
        int reactions=new MessageReactions(row,w-(hud()?4:16)-18).height();
        int room=(hud()?h-39:h-43)-attachmentSpace()-top-15-quote-1-reactions;
        int lines=Math.clamp(PhoneRow.wrap(row,w-(hud()?4:16)).size(),1,Math.max(1,room/font.lineHeight));
        return (grouped?0:15)+quote+Math.max(image?24:10,lines*font.lineHeight+1)+reactions;
    }
    private <T extends AbstractWidget & PhoneViewport.Clipped> void startViewport(int height,boolean reverse,PhoneViewport.Cell[] cells,java.util.function.IntFunction<T> factory){
        viewport=new PhoneViewport<T>(motion,x+8,y+top,w-16,height,reverse,cells,factory,this::addWidget,this::removeWidget);
        if(!anchorId.isEmpty() && cells.length>0){
            for(int i=0;i<cells.length;i++)if(anchorId.equals(str(entries.get(i),"id"))){motion.snap(cells[i].start()+anchorOffset);break;}
            anchorId="";motion.move(pageImpulse);
        }
        viewport.position(System.nanoTime());addRenderableOnly(viewport);
    }
    private boolean moreServerRows(){
        if(windowPages.isEmpty() || entries.isEmpty() || !entries.getLast().has("seq"))return false;
        return entries.getLast().get("seq").getAsLong()!=knownEnd && windowPages.getLast().rows().size()>=(page.equals("Quack")?20:25);
    }
    private void scrollButtons(){
        if(scrollNewer!=null)scrollNewer.active=!motion.atStart() || !pages.isEmpty();
        if(scrollOlder!=null)scrollOlder.active=!motion.atEnd() || moreServerRows();
    }
    private void latestPage(){
        before=0;first=0;pages.clear();chatPageUpper.clear();windowPages.clear();pageDirection=0;knownEnd=-1;rowsBeforeWindow=0;anchorId="";motion.reset();
    }
    private void scrollPixels(double distance){
        if(viewport==null || distance==0 || pageDirection!=0)return;
        if(motion.move(distance) || loading || reading)return;
        boolean older=distance>0;
        if(older?(!motion.atEnd() || !moreServerRows()):(!motion.atStart() || pages.isEmpty()))return;
        pageDirection=older?1:-1;pageOrigin=before;pageImpulse=distance;before=older?entries.getLast().get("seq").getAsLong():pages.peek();refresh();
    }
    private void scroll(boolean older){
        if(viewport!=null){scrollPixels((older?1:-1)*Math.max(20,viewport.height()-18));return;}
        if(loading || reading && drawnEntries==0)return;
        if(older){
            if(first+visible<drawnEntries){first+=Math.max(1,visible);drawControls();}
            else if(!reading && !entries.isEmpty() && entries.getLast().has("seq") && entries.size()>=(page.equals("Quack")?20:25)){
                pages.push(before);before=entries.getLast().get("seq").getAsLong();
                if(hud() && page.equals("Conversation"))chatPageUpper.put(before,entries.getLast().get("created").getAsLong());
                first=0;refresh();
            }
        }else if(first>0){first=Math.max(0,first-Math.max(1,visible));drawControls();}
        else if(!reading && !pages.isEmpty()){chatPageUpper.remove(before);before=pages.pop();first=0;refresh();}
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(popupRow!=null)return true;
        if(commandBar!=null && commandBar.suggestions.mouseScrolled(dy))return true;
        if(page.equals("Story") && insideCaption(mx,my) && dy!=0){
            scrollDetail(dy<0?2:-2);return true;
        }
        if(viewport!=null){
            if(dy!=0 && viewport.contains(mx,my)){scrollPixels(dy*(page.equals("Conversation")?24:-24));return true;}
            return super.mouseScrolled(mx,my,dx,dy);
        }
        if(page.equals("Message") && dy!=0){
            scrollDetail(dy<0?2:-2);return true;
        }
        if(drawnEntries>0 && mx>=x && mx<=x+w && my>y+top && my<y+h-35 && dy!=0){scroll(page.equals("Conversation")?dy>0:dy<0);return true;}
        return super.mouseScrolled(mx,my,dx,dy);
    }
    static String str(JsonObject o,String key) {return o.has(key)&&!o.get(key).isJsonNull()?o.get(key).getAsString():"";}
    private boolean compactStory(){return h<230;}
    private int storyPictureHeight(){return compactStory()?Math.clamp(h-133,24,49):Math.clamp((h-144)/2,38,78);}
    private int storyPictureWidth(){return compactStory()?Math.min(w/3,storyPictureHeight()):w-20;}
    private int captionLeft(){return page.equals("Story") && compactStory()?15+storyPictureWidth():10;}
    private int detailBodyTop(){return page.equals("Story")?(compactStory()?49:52+storyPictureHeight()):selectedQuote.isEmpty()?36:48;}
    private int detailLines(){
        if(page.equals("Story"))return Math.min(detailText().size(),Math.max(1,(compactStory()?storyPictureHeight()-14:Math.min(31,h-detailBodyTop()-99))/font.lineHeight));
        return Math.max(1,((ownMessage?h-83:h-62)-detailBodyTop()-3)/font.lineHeight);
    }
    private int storyCommentsTop(){
        return Math.max(33+storyPictureHeight(),detailBodyTop()+detailLines()*font.lineHeight)+4;
    }
    private boolean insideCaption(double mx,double my){
        return mx>=x+captionLeft() && mx<x+w-5 && my>=y+detailBodyTop() && my<y+detailBodyTop()+detailLines()*font.lineHeight;
    }
    private List<net.minecraft.util.FormattedCharSequence> detailText(){
        boolean story=page.equals("Story");
        int width=Math.max(1,w-captionLeft()-10);
        String text=!story&&selectedType.equals("voice")?ClipLength.body(selectedText,selectedDuration):selectedText;
        if(detailWidth!=width || detailWasStory!=story || !detailValue.equals(text)){
            detailWasStory=story;detailValue=text;detailWidth=width;detailWrapped=font.split(MessageLinks.styled(text,story),width);
        }
        return detailWrapped;
    }
    private void scrollDetail(int delta){
        detailLine=Math.clamp(detailLine+delta,0,Math.max(0,detailText().size()-detailLines()));
    }
    static String link(String text) {
        var links=MessageLinks.find(text);return links.isEmpty()?"":links.getFirst();
    }
    private static String replyLabel(String text,String type,int duration){
        if(type.equals("voice"))return ClipLength.label("Voice clip",duration)+(text.isBlank()?"":" · "+text);
        if(!text.isBlank())return text;
        return switch(type){case "sticker"->"Sticker";case "voice"->"Voice clip";case "photo"->"Photo";default->"Earlier message";};
    }
    private void confirmMessageDelete(String id){
        var target=params("thread",thread,"id",id);
        if(thread.equals("team"))target.addProperty("teamContext",expectedTeam);
        it.unimi.dsi.fastutil.booleans.BooleanConsumer result=yes->{
            minecraft.setScreen(this);
            if(yes)call("delete_message",target,r->go("Conversation"));
        };
        Component question=Component.literal("Delete your message?"),detail=Component.literal("Saved and forwarded copies stay available.");
        minecraft.setScreen(handset()?new PhoneConfirmation(question,detail,result):
                new net.minecraft.client.gui.screens.ConfirmScreen(result,question,detail));
    }
    private void quickAction(String choice,JsonObject row) {
        String text=str(row,"text");
        switch(choice) {
            case "React" -> {
                if(str(row,"id").isBlank())return;
                var window=minecraft.getWindow();
                popupX=(int)(minecraft.mouseHandler.xpos()*width/window.getScreenWidth());popupY=(int)(minecraft.mouseHandler.ypos()*height/window.getScreenHeight());
                reactionMenu=true;popupRow=row;drawControls();
            }
            case "Reply" -> {reply=str(row,"id");replyPreview=replyLabel(text,str(row,"type"),ClipLength.from(row,"durationMs"));drawControls();if(!hud() && field!=null)setFocused(field);}
            case "Copy" -> {minecraft.keyboardHandler.setClipboard(text);status="Copied";}
            case "Link" -> MessageLinks.open(this,text);
        }
    }
    private String label(JsonObject r) {
        return switch(page){
            case "Contacts","Add member"->str(r,"number")+"   "+str(r,"nickname");
            case "New chat"->str(r,"title")+" · "+DuOsEntry.recipientStatus(r);
            case "Members"->str(r,"number")+"   "+str(r,"name");
            case "Messages"->str(r,"title")+(r.get("unread").getAsInt()>0?"  • "+str(r,"unread"):"");
            case "Conversation"->str(r,"name")+"  "+(str(r,"asset").isEmpty()?str(r,"text"):"["+str(r,"type")+"] "+str(r,"text"));
            case "Quack"->str(r,"name")+"  ♥ "+str(r,"likes");
            case "Mentions"->str(r,"name")+" · "+str(r,"text");
            default->str(r,"title");
        };
    }
    private void choose(JsonObject row) {
        switch(page){
            case "Messages"->{selectThread(str(row,"id"),str(row,"title"));groupIcon=str(row,"groupIcon");
                threadMuted=row.has("muted") && row.get("muted").getAsInt()!=0;go("Conversation");}
            case "Add member"->addMember(str(row,"number"));
            case "New chat"->openDirect(str(row,"number").isEmpty()?params("recipient",str(row,"id")):params("number",str(row,"number")));
            case "Contacts"->{contactName=str(row,"nickname");contactNumber=str(row,"number");contactId=str(row,"id");go("Contact");openContactId();}
            case "Members"->openDirect(params("number",str(row,"number")));
            case "Conversation"->{rememberThreadPosition();selectedId=str(row,"id");selectedText=str(row,"text");selectedQuote=PhoneRow.quote(row);selectedType=str(row,"type");asset=str(row,"asset");selectedDuration=ClipLength.from(row,"durationMs");
                ownMessage=minecraft!=null && minecraft.player!=null && minecraft.player.getUUID().toString().equals(str(row,"author"));go("Message");}
            case "Quack"->selectStory(row,false);
            case "Mentions"->call("quack_post",params("id",str(row,"story")),r->selectStory(r.getAsJsonObject("post"),true));
            default->{
                asset=str(row,"id");selectedType=str(row,"type");
                if(listMode.equals("attach")){
                    attached=asset;namedAttachment=asset;attachmentName=str(row,"title");attachmentKind=selectedType;
                    listMode="";go("Conversation");
                }
                else if(listMode.equals("post")){if(selectedType.equals("photo")){listMode="";form("post","Caption");}}
                else showPicture(asset);
            }
        }
    }
    private void selectStory(JsonObject row,boolean fromMentions){
        if(!str(row,"id").equals(str(selectedStory,"id"))){commentDraft="";commentOp="";commentSentText="";}
        selectedStory=row;storyFromMentions=fromMentions;checkStoryTags=true;openStory();
    }
    private void openStory(){
        selectedId=str(selectedStory,"id");asset=str(selectedStory,"asset");selectedText=str(selectedStory,"caption");go("Story");
    }
    private void storyDetail(boolean focus,int cursor,int selection){
        toolbar("View photo",1,()->showPicture(asset));
        boolean liked=selectedStory.has("liked") && selectedStory.get("liked").getAsBoolean();
        toolbar(liked?"Unlike":"Like",0,()->{
            var q=params("id",selectedId);q.addProperty("liked",!liked);
            call("like",q,r->{selectedStory.addProperty("liked",!liked);drawControls();});
        });
        if(minecraft.player!=null && str(selectedStory,"person").equals(minecraft.player.getUUID().toString()))
            toolbar("Delete post",2,()->call("delete_post",params("id",selectedId),r->go("Quack")));
        else if(selectedStory.has("person") && !(selectedStory.has("contact") && selectedStory.get("contact").getAsBoolean()))
            toolbar("Add contact",2,()->call("story_contact",params("id",selectedId),r->{
                selectedStory.addProperty("contact",true);status="Added to Contacts";drawControls();
            }));

        int bar=h-45;
        var draft=new ParagraphField(font,x+30,y+bar+2,w-59,20,Component.literal("Comment · @tag"),280);
        draft.wrap(2);draft.setBordered(false);draft.setValue(commentDraft);
        draft.setTooltip(Tooltip.create(Component.literal(TAG_HINT)));
        field=addRenderableWidget(draft);
        var post=addRenderableWidget(new SocialControl(x+w-25,y+bar,18,21,"Post comment",SocialControl.Icon.SEND,"",false,this::postComment));
        post.active=!commentDraft.isBlank();
        draft.setResponder(value->{commentDraft=value;post.active=!value.isBlank();});
        if(focus){
            setFocused(draft);draft.moveCursorTo(Math.clamp(cursor,0,commentDraft.length()),false);
            draft.setHighlightPos(Math.clamp(selection,0,commentDraft.length()));
        }
        socialButton("Emoji",SocialControl.Icon.EMOJI,7,bar,18,21,this::emoji);

        top=storyCommentsTop()+13;
        int rowWidth=w-20,offset=0;
        var cells=new PhoneViewport.Cell[entries.size()];
        var wrapped=new ArrayList<List<net.minecraft.util.FormattedCharSequence>>();
        for(int i=0;i<entries.size();i++){
            var lines=font.split(Component.literal(str(entries.get(i),"text")),Math.max(1,rowWidth-10));
            wrapped.add(lines);int size=22+Math.max(1,lines.size())*font.lineHeight;
            cells[i]=new PhoneViewport.Cell(2,offset,size);offset+=size+3;
        }
        startViewport(bar-top-3,false,cells,i->new StoryCommentRow(rowWidth,cells[i].height(),entries.get(i),wrapped.get(i),()->{
            selectedComment=entries.get(i);deleteCommentOp=UUID.randomUUID().toString();go("Delete comment");
        }));
    }
    private void postComment(){
        if(loading || field==null)return;
        String text=field.getValue().strip();if(text.isEmpty())return;
        if(commentOp.isEmpty() || !text.equals(commentSentText)){commentOp=UUID.randomUUID().toString();commentSentText=text;}
        call("story_comment",params("id",str(selectedStory,"id"),"text",text,"op",commentOp),r->{
            if(commentDraft.strip().equals(text))commentDraft="";
            commentOp="";commentSentText="";
            openStory();setFocused(field);
        });
    }
    private void rememberThreadPosition(){
        var saved=new ArrayDeque<>(pages);long cursor=before;String anchor="";int offset=0;
        var point=viewport==null?null:viewport.anchor();
        if(point!=null && point.index()<entries.size()){
            var row=entries.get(point.index());anchor=str(row,"id");offset=point.pixelsFromStart();
            for(var slice:windowPages){if(slice.rows().contains(row)){cursor=slice.cursor();break;}saved.push(slice.cursor());}
        }
        returnPosition=new ThreadPosition(thread,cursor,List.copyOf(saved),first,anchor,offset);
    }
    private void returnToThread(){restoreThread=true;go("Conversation");}
    void showPicture(String id){showPicture(id,false);}
    private void showPicture(String id,boolean received) {
        draftPhoto=page.equals("Conversation") && !received;
        if(draftPhoto)rememberThreadPosition();
        photoBack=received?"Conversation":page;asset=id;pickingCrop=false;cropX=cropEndX=cropY=cropEndY=0;credit="";
        if(page.equals("Story"))selectedType="photo";
        go("Photo");
        var q=params("asset",id);q.addProperty("display",true);
        int view=generation;
        call("open",q,r->PhotoTextures.decode(str(r,"data"),()->minecraft.screen==this && generation==view,im->{
            picW=im.getWidth();picH=im.getHeight();picture=minecraft.getTextureManager().register("dusmp_photo",new net.minecraft.client.renderer.texture.DynamicTexture(im));
            sourceW=r.has("width")?r.get("width").getAsInt():picW;sourceH=r.has("height")?r.get("height").getAsInt():picH;
            credit=str(r,"creator");selectedType=str(r,"type");
        },()->status="Could not display image"));
    }
    private void openContactId(){
        IdentityScreen.openContact(this,contactId,contactName);
    }
    private void openContact(boolean dial){
        call("dm",params("number",contactNumber),r->{selectThread(str(r,"thread"),contactName);
            go("Conversation");if(dial)Voice.call(this,thread);});
    }
    private void form(String action,String hint) {form(action,hint,"");}
    private void form(String action,String hint,String value) {formAction=action;formHint=hint;formOrigin=page;formValue=value;go("Form");}
    private void submitForm() {
        String text=value();var q=params("thread",thread,"title",text,"asset",asset,"caption",text);
        if(formAction.equals("contact")){
            if(text.isBlank()){status="Enter a player name or phone number";return;}
            var contact=params("lookup",text,"nickname",contactAliasValue.strip());
            contact.addProperty("customNickname",!contactAliasValue.isBlank());
            call("contact",contact,r->go("Contacts"));return;
        }
        if(formAction.equals("edit_contact")){
            var contact=params("number",contactNumber,"nickname",text);
            contact.addProperty("customNickname",true);
            call("contact",contact,r->go("Contacts"));
            return;
        }
        if(formAction.equals("edit_message")){
            var edit=params("thread",thread,"id",editId,"expectedText",editOriginal,"text",text);
            if(thread.equals("team"))edit.addProperty("teamContext",editTeam);
            call("edit_message",edit,r->returnToThread());return;
        }
        if(formAction.equals("crop")){
            if(text.isBlank()){status="Give your sticker a name";return;}
            var box=new JsonArray();box.add(Math.min(cropX,cropEndX));box.add(Math.min(cropY,cropEndY));
            box.add(Math.max(cropX,cropEndX));box.add(Math.max(cropY,cropEndY));q.add("box",box);
        }
        if(formAction.equals("invite_call")){
            q.addProperty("number",text);q.addProperty("call",Calls.id);
            call(formAction,q,r->{Calls.update(r);go("Calls");});return;
        }
        if(formAction.equals("call_number")){
            if(!text.matches("[0-9]{3}")){status="Enter a three-digit number";return;}
            call("dm",params("number",text),r->{go("Calls");Voice.call(this,str(r,"thread"));});return;
        }
        if(Set.of("add","remove").contains(formAction)) {
            String[] parts=text.split("\\s+",2);q.addProperty("number",parts[0]);if(parts.length>1){q.addProperty("nickname",parts[1]);q.addProperty("customNickname",true);}
        }
        call(formAction,q,r->{if(r.has("thread")){selectThread(str(r,"thread"),r.has("title")?str(r,"title"):text);go("Conversation");}
            else if(formAction.equals("crop")){
                if(photoBack.equals("Message")||photoBack.equals("Story")) gallerySource=new GallerySource(photoBack,asset);
                go("Stickers");
            }else go(switch(formAction){case "post"->"Quack";default->"Members";});});
    }
    void send() {
        if(field==null)return;
        if(hud() && value().startsWith("/")){
            if(commandBar==null)commandEdited(value());
            commandBar.execute();minecraft.setScreen(new SystemChatScreen(thread));return;
        }
        if(thread.equals("global") && pendingGlobal!=null){retryGlobal();return;}
        if(thread.equals("team") && (expectedTeam.isEmpty() || staleTeam())){
            status="Choose your current team before sending";return;
        }
        var q=params("thread",thread,"text",value(),"asset",attached,"reply",reply);
        if(thread.equals("team"))q.addProperty("teamContext",expectedTeam);
        String sentTeam=thread.equals("team")?expectedTeam:"";
        remember();
        var sentDraft=thread.equals("team")?teamDrafts.get(sentTeam):drafts.get(thread);
        if(loading || value().isEmpty() && attached.isEmpty())return;
        String signature=q.toString(),audience=thread,sentText=field.getValue();
        var old=attempts.get(audience);
        var attempt=old!=null && old.signature().equals(signature)?old:new SendAttempt(signature,UUID.randomUUID().toString());
        attempts.put(audience,attempt);q.addProperty("op",attempt.op());
        int view=generation;
        loading=true;busySince=System.nanoTime();progress="Sending…";
        if(audience.equals("global")){
            Handset.request("stage_global",q,r->{
                if(view!=generation || minecraft.screen!=this)return;
                loading=false;
                if(r.has("error")){status=str(r,"error");refresh();return;}
                if(r.has("removed")){clearGlobalDraft();return;}
                pendingGlobal=q.deepCopy();
                pendingGlobal.addProperty("id",str(r,"id"));pendingGlobal.addProperty("relay",str(r,"relay"));
                globalRelayReady=true;lastGlobalAttempt=0;latestPage();
                retryGlobal();drawControls();refresh();
            });
            return;
        }
        Handset.request("send",q,r->{
            if(!r.has("error")){
                attempts.remove(audience,attempt);drafts.remove(audience,sentDraft);
                if(!sentTeam.isEmpty() && teamDrafts.get(sentTeam).equals(sentDraft))teamDrafts.save(sentTeam,TeamDrafts.Draft.EMPTY);
            }
            if(view!=generation || minecraft.screen!=this)return;
            loading=false;
            if(r.has("error")){status=str(r,"error");return;}
            if(field!=null && field.getValue().equals(sentText))field.setValue("");
            if(attached.equals(str(q,"asset")))attached="";
            if(reply.equals(str(q,"reply"))){reply="";replyPreview="";}
            latestPage();sent(str(q,"thread"));drawControls();refresh();
        });
    }
    private void updateGlobalDraft(JsonObject requested,JsonObject response){
        globalRelayReady=response.get("relayReady").getAsBoolean();
        if(pendingGlobal!=null && !str(requested,"awaiting").equals(str(pendingGlobal,"id")))return;
        if(response.get("globalDraft").isJsonObject()){
            JsonObject draft=response.getAsJsonObject("globalDraft");
            if(pendingGlobal==null || !str(draft,"id").equals(str(pendingGlobal,"id"))){
                pendingGlobal=draft.deepCopy();
                if(!"voice".equals(str(draft,"type"))){
                    attached=str(draft,"asset");reply=str(draft,"reply");replyPreview=PhoneRow.quote(draft);
                    if(field!=null)field.setValue(str(draft,"text"));
                    drafts.put("global",new TeamDrafts.Draft(str(draft,"text"),attached,reply,replyPreview));
                }
                status="Global draft awaiting relay";drawControls();
            }
        }else if(pendingGlobal!=null && str(response,"acknowledged").equals(str(pendingGlobal,"id"))){
            clearGlobalDraft();sent("global");
        }else if(pendingGlobal!=null){
            clearGlobalDraft();status="Draft discarded";
        }
    }
    private void clearGlobalDraft(){
        boolean standaloneClip=pendingGlobal!=null && "voice".equals(str(pendingGlobal,"type"));
        pendingGlobal=null;lastGlobalAttempt=0;attempts.remove("global");
        if(!standaloneClip){
            drafts.remove("global");if(field!=null)field.setValue("");
            reply="";attached="";
        }
        latestPage();drawControls();
    }
    private void retryGlobal(){
        if(pendingGlobal==null || loading)return;
        if(!globalRelayReady || minecraft.getConnection()==null){status="Global relay is reconnecting";return;}
        long now=System.currentTimeMillis();
        if(now-lastGlobalAttempt<2000){status="Waiting for Global confirmation";return;}
        lastGlobalAttempt=now;
        minecraft.getConnection().sendChat(str(pendingGlobal,"relay"));
        status="Waiting for Global confirmation";
    }
    private void cancelGlobal(){
        if(pendingGlobal==null)return;
        call("cancel_global",params("id",str(pendingGlobal,"id")),r->{
            clearGlobalDraft();status=r.get("accepted").getAsBoolean()?"Sent":"Draft discarded";refresh();
        });
    }
    @Override public void upload(byte[] bytes,String type,String name) {
        var q=params("type",type,"title",name,"data",Base64.getEncoder().encodeToString(bytes));
        call("upload",q,r->go("Gallery"));
    }
    JsonObject clipDestination(){
        var target=params("thread",thread,"reply",reply,"type","voice","title","Voice note","op",UUID.randomUUID().toString());
        if(thread.equals("team"))target.addProperty("teamContext",expectedTeam);
        return target;
    }
    void clipAccepted(JsonObject target,JsonObject result){
        if(target.has("teamContext") && !str(target,"teamContext").equals(expectedTeam))return;
        if(reply.equals(str(target,"reply"))){reply="";replyPreview="";}
        if(!result.has("removed") && result.has("relay")){
            pendingGlobal=result.deepCopy();pendingGlobal.addProperty("type","voice");
            globalRelayReady=true;lastGlobalAttempt=0;retryGlobal();
        }
        if(!result.has("relay"))sent(str(target,"thread"));
        latestPage();drawControls();refresh();
    }
    void back() {
        switch(page){
            case "Home" -> onClose();
            case "Conversation" -> {if(hud()) onClose();else go("Messages");}
            case "Members" -> go("Conversation");
            case "Message" -> returnToThread();
            case "Group icon","Add member" -> go("Members");
            case "New chat" -> go("Messages");
            case "Participant" -> go(Calls.members().isEmpty()?"Calls":"Participants");
            case "Participants" -> go("Calls");
            case "Story" -> go(storyFromMentions?"Mentions":"Quack");
            case "Mentions" -> go("Quack");
            case "Delete comment" -> openStory();
            case "Photo" -> {if(photoBack.equals("Story"))openStory();else if(photoBack.equals("Conversation"))returnToThread();else go(photoBack.isBlank()?"Gallery":photoBack);}
            case "Cards","Contact" -> go("Contacts");
            case "Gallery","Stickers" -> {
                String previous=listMode;listMode="";
                if(gallerySource!=null && previous.isEmpty()){
                    GallerySource source=gallerySource;gallerySource=null;asset=source.photo();selectedType="photo";
                    if(source.page().equals("Story"))openStory();else go(source.page());
                }else go(previous.equals("attach")?"Conversation":previous.equals("post")?"Quack":"Home");
            }
            case "Form" -> {
                if(formAction.equals("edit_message"))returnToThread();
                else if(formOrigin.equals("Photo")){String returnPage=photoBack;showPicture(asset);photoBack=returnPage;}
                else{
                    if(formAction.equals("post") && formOrigin.equals("Gallery"))listMode="post";
                    go(formOrigin.isEmpty()?"Home":formOrigin);
                }
            }
            default -> go("Home");
        }
    }
    @Override public void setStatus(String message){status=message;}
    void cameraGallery(){go("Gallery");}
    void storyGallery(){listMode="post";go("Gallery");}
    void capturedStory(String id){asset=id;selectedType="photo";form("post","Caption or #hashtag");}
    private void searchStories(String query){
        searchAt=0;storySearchText=query;
        if(page.equals("Quack") && storyQuery.equals(query.strip()))return;
        storyQuery=query.strip();go("Quack");
    }
    void refreshVoice(){if(Set.of("Settings","Calls","Participant","Participants").contains(page))drawControls();}
    boolean readingTeam(){return page.equals("Conversation") && thread.equals("team");}
    boolean handset(){return !hud();}
    String destination(){return thread.equals("team")?teamDrafts.label(expectedTeam):title.isBlank()?thread:title;}
    void inviteCall(){form("invite_call","Phone number");}
    @Override public void onFilesDrop(List<java.nio.file.Path> paths) {
        if(page.equals("Gallery") && paths.size()==1) Media.importFile(this,paths.getFirst());
    }
    void showCallMembers(){go("Participants");}
    void setting(String name,int index,SettingTile.Icon glyph,boolean checked,boolean muted,Runnable action){
        int gap=5, usableWidth=w-20, usableHeight=h-57;
        int threeAcross=Math.min((usableWidth-2*gap)/3,(usableHeight-2*gap)/3);
        int fourAcross=Math.min((usableWidth-3*gap)/4,(usableHeight-gap)/2);
        int columns=fourAcross>threeAcross?4:3;
        int side=Math.clamp(Math.max(threeAcross,fourAcross),10,42),row=index/columns;
        int count=Math.min(columns,7-row*columns);
        int left=x+(w-count*side-(count-1)*gap)/2,top=y+34;
        addRenderableWidget(new SettingTile(left+(index%columns)*(side+gap),top+row*(side+gap),side,name,glyph,checked,muted,action));
    }
    void voiceButton(String label,int row,Runnable f){button(label,10,row+(page.equals("Calls")?5:0),w-20,f);}
    void voiceRequest(String action,JsonObject q,Consumer<JsonObject> c){call(action,q,c);}
    @Override public void tick(){
        if(page.equals("Home"))homePhoto.tick();
        if(page.equals("Settings") && settingsState!=Voice.settingsState())drawControls();
        long now=System.nanoTime();
        if(socialConversation() && field instanceof ParagraphField p && socialKeyboard()==null
                && (p.rows()-1)*font.lineHeight!=composerExtra)drawControls();
        if(page.equals("Story") && before==0 && windowPages.size()<=1 && motion.atStart() && !reading && !loading && now>=nextCommentsRefresh)refresh();
        if(page.equals("Quack") && searchAt!=0 && now>=searchAt)searchStories(storySearchText);
        if(status.equals("Sent") && now>sentUntil)status="";
        if((socialRefresh || (page.equals("Messages") || page.equals("New chat")) && now>nextSocialRefresh) && !loading && !reading && Handset.idle())refresh();
        if(++clock%8==3 && watchingLatest() && System.nanoTime()-lastCombinedPoll>800_000_000L)refresh();
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override public boolean keyPressed(int key,int scan,int mods){
        if((page.equals("Add member") || page.equals("New chat")) && getFocused()==field && (key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER)){
            submitPickerNumber();return true;
        }
        if(storySearch!=null && storySearch.isFocused() && (key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER)){
            searchStories(storySearchText);return true;
        }
        if(getFocused()!=null && !children().contains(getFocused()))setFocused(null);
        if(popupRow!=null){
            if(key==GLFW.GLFW_KEY_ESCAPE){popupRow=null;drawControls();return true;}
            return super.keyPressed(key,scan,mods);
        }
        if(commandBar!=null && commandBar.key(key,scan,mods))return true;
        if(page.equals("Message") && (key==GLFW.GLFW_KEY_PAGE_UP || key==GLFW.GLFW_KEY_PAGE_DOWN)){
            scrollDetail((key==GLFW.GLFW_KEY_PAGE_UP?-1:1)*detailLines());return true;
        }
        if((viewport!=null || page.equals("Conversation")) && (key==GLFW.GLFW_KEY_PAGE_UP || key==GLFW.GLFW_KEY_PAGE_DOWN)){
            scroll(page.equals("Conversation")?key==GLFW.GLFW_KEY_PAGE_UP:key==GLFW.GLFW_KEY_PAGE_DOWN);return true;
        }
        if(key==GLFW.GLFW_KEY_ENTER && field!=null && (hud() || getFocused()==field || page.equals("Form") || getFocused()==null)){
            if((mods&GLFW.GLFW_MOD_SHIFT)!=0 && field instanceof ParagraphField && field.canConsumeInput()){
                field.insertText("\n");return true;
            }
            if(page.equals("Form"))submitForm();else if(page.equals("Story"))postComment();else send();
            return true;
        }
        if(key==GLFW.GLFW_KEY_ESCAPE){back();return true;}
        return super.keyPressed(key,scan,mods);
    }
    @Override protected void insertText(String text,boolean overwrite){
        if(!hud() || !page.equals("Conversation") || field==null || !field.canConsumeInput())return;
        if(overwrite)field.setValue(text);else field.insertText(text);setFocused(field);
    }
    @Override public boolean charTyped(char c,int modifiers) {
        if(hud() && page.equals("Conversation") && c=='/' && value().isEmpty()){commands();return true;}
        return super.charTyped(c,modifiers);
    }
    private int imageCoord(double coordinate,int start,int pixels,int original) {
        return (int)Math.round(Math.max(0,Math.min(1,(coordinate-start)/(double)Math.max(1,pixels)))*original);
    }
    @Override public boolean mouseClicked(double mx,double my,int btn){
        if(popupRow!=null){
            for(var action:List.copyOf(popupButtons))if(action.mouseClicked(mx,my,btn))return true;
            popupRow=null;drawControls();return true;
        }
        if(commandBar!=null && commandBar.suggestions.mouseClicked(mx,my,btn))return true;
        if(btn==0 && page.equals("Story") && mx>=x+10 && mx<x+10+storyPictureWidth() && my>=y+33 && my<y+33+storyPictureHeight()){
            showPicture(asset);return true;
        }
        if(btn==0 && (page.equals("Message") || page.equals("Story")) && insideCaption(mx,my)){
            var lines=detailText();int line=(int)((my-y-detailBodyTop())/font.lineHeight);
            if(line<detailLines() && detailLine+line<lines.size()){
                var part=lines.get(detailLine+line);int at=(int)Math.floor(mx-x-captionLeft());
                if(page.equals("Story") && at>=0 && at<font.width(part)){
                    var style=font.getSplitter().componentStyleAtWidth(part,at);
                    if(style!=null && style.getInsertion()!=null){searchStories(style.getInsertion());return true;}
                }
                if(MessageLinks.click(this,part,at))return true;
            }
        }
        if(page.equals("Photo") && pickingCrop && picture!=null && mx>=pictureX && mx<pictureX+pictureWidth && my>=pictureY && my<pictureY+pictureHeight && btn==0){
            cropX=cropEndX=imageCoord(mx,pictureX,pictureWidth,sourceW);cropY=cropEndY=imageCoord(my,pictureY,pictureHeight,sourceH);return true;
        }
        return super.mouseClicked(mx,my,btn);
    }
    @Override public void setFocused(net.minecraft.client.gui.components.events.GuiEventListener target){
        // A button can navigate during mouseClicked, before vanilla assigns focus to the clicked widget.
        // Keep the new page's focus when the old widget has already been removed.
        if(target!=null && !children().contains(target))return;
        super.setFocused(target);
        if(target!=null && viewport!=null && minecraft!=null && minecraft.getLastInputType().isKeyboard())viewport.reveal(target);
    }
    @Override public boolean mouseDragged(double mx,double my,int btn,double dx,double dy){
        if(page.equals("Photo") && pickingCrop && btn==0){cropEndX=imageCoord(mx,pictureX,pictureWidth,sourceW);cropEndY=imageCoord(my,pictureY,pictureHeight,sourceH);return true;}
        return super.mouseDragged(mx,my,btn,dx,dy);
    }
    @Override public boolean mouseReleased(double mx,double my,int btn){
        if(page.equals("Photo") && pickingCrop && btn==0 && Math.abs(cropX-cropEndX)>1 && Math.abs(cropY-cropEndY)>1){
            pickingCrop=false;form("crop","Sticker name");return true;
        }
        return super.mouseReleased(mx,my,btn);
    }
    private void frameHomeWidget(GuiGraphics g,net.minecraft.client.gui.navigation.ScreenRectangle box){
        int left=x+box.left(),top=y+box.top();
        DuOsTheme.cut(g,left-1,top-1,box.width()+2,box.height()+2,1,DuOsTheme.LINE);
        g.fill(left,top,left+box.width(),top+box.height(),DuOsTheme.SURFACE);
    }
    private void renderHomeWidgets(GuiGraphics g,int mx,int my){
        frameHomeWidget(g,homeLayout.player());
        var box=homeLayout.photo();
        frameHomeWidget(g,box);
        int left=x+box.left(),top=y+box.top();
        var thumb=homePhoto.image();
        if(thumb!=null){thumb.cover(g,left,top,box.width(),box.height());return;}
        int icon=Math.min(16,Math.min(box.width(),box.height())/2);
        DuOsTheme.icon(g,AppTile.App.GALLERY,left+(box.width()-icon)/2,top+(box.height()-icon)/2,icon);
        if(mx>=left && mx<left+box.width() && my>=top && my<top+box.height())
            setTooltipForNextRenderPass(Component.literal(homePhoto.hint()));
    }
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        String heading=switch(page){
            case "Gallery","Stickers"->"Gallery";
            case "Messages"->"Chats";
            case "Participants" -> "People in this call"; case "Participant" -> "Participant";
            case "Photo"->selectedType.equals("sticker")?"Sticker":"Photo";
            case "Conversation"->title;
            case "Form"->switch(formAction){
                case "call_number"->"Call a number";case "invite_call"->"Invite to call";
                case "crop"->"Create sticker";case "post"->"New post";case "contact"->"Save contact";case "edit_contact"->"Edit nickname";case "group"->"New group";
                case "add"->"Add member";case "remove"->"Remove member";case "rename"->"Rename group";default->formHint;
            };
            default->page;
        };
        if(hud()){
            if(page.equals("Conversation"))ChatHudStyle.hud(g,x,y+h-37-attachmentSpace(),w,staleTeam()?h-37:transcriptHeight,width,height);
            else{
                ChatHudStyle.panel(g,x,y,w,h);
                g.drawCenteredString(font,font.plainSubstrByWidth(heading,w-67),x+w/2,y+12,ChatHudStyle.TEXT);
            }
        }else{
            DuOsTheme.handset(g,x,y,w,h,page.equals("Home"));
            if(page.equals("Home")){
                DuOsTheme.launcher(g,x,y,w,Handset.myNumber,readError?status:"",mx,my);
                renderHomeWidgets(g,mx,my);
            }
            else if(page.equals("Conversation"))socialSurface(g);
            else DuOsTheme.title(g,x,y,w,heading,DuOsTheme.appFor(page.equals("Form")?formOrigin:page,photoBack),headerTools>0?headerTools*21:page.equals("Photo")?55:0);
        }
        if(staleTeam() && page.equals("Conversation"))
            g.drawString(font,"Your team changed. Choose where to continue.",x+10,y+41,0xffffcb80,false);
        if(page.equals("Form"))g.drawString(font,font.plainSubstrByWidth(formHint,w-20),x+10,y+45,DuOsTheme.PAPER,false);
        if(page.equals("Add member") || page.equals("New chat")){
            String prompt=status.isEmpty()?"3-digit number":status;
            g.drawString(font,font.plainSubstrByWidth(prompt,w-20),x+10,y+33,status.isEmpty()?DuOsTheme.PAPER:0xff89392c,false);
            if(page.equals("Add member"))g.drawString(font,"Saved contacts",x+10,y+69,DuOsTheme.PAPER,false);
        }
        if(page.equals("Contact")){
            DuOsTheme.cut(g,x+10,y+32,w-20,29,2,DuOsTheme.SURFACE);
            PhoneHeads.draw(g,contactId,contactName,x+14,y+35,22);
            g.drawString(font,font.plainSubstrByWidth(contactName,w-57),x+43,y+36,DuOsTheme.PAPER,false);
            g.drawString(font,"# "+contactNumber,x+43,y+48,DuOsTheme.MINT,false);
        }
        if(page.equals("Calls")){
            String line=Calls.active()?String.join(", ",Calls.members().stream().map(Calls.Person::name).toList()):Handset.myNumber.isEmpty()?"":("Your number · "+Handset.myNumber);
            g.drawString(font,font.plainSubstrByWidth(line,w-20),x+10,y+36,DuOsTheme.MINT,false);
        }else if(page.equals("Participant") && participant!=null){
            var active=Calls.members().stream().filter(p->p.uuid().equals(participant.uuid())).findFirst();
            CallBanner.head(g,active.orElse(participant),x+11,y+38,32);
            g.drawString(font,font.plainSubstrByWidth(participant.name(),w-61),x+50,y+41,DuOsTheme.PAPER,false);
            String line=active.map(Calls.Person::label).orElse("Left the call");
            g.drawString(font,line,x+50,y+56,DuOsTheme.MUTED,false);
            if(active.isPresent() && active.get().joined() && !participant.uuid().equals(minecraft.player.getUUID()))
                g.drawString(font,"Player volume · "+Voice.playerVolume(participant.uuid())+"%",x+10,y+79,DuOsTheme.MINT,false);
        }
        if(!hud() && entries.isEmpty() && !reading && !readError && !data.isEmpty()){
            String empty=switch(page){
                case "Add member"->"No contacts to add";case "New chat"->"No players listed";case "Gallery"->"Your gallery is empty";case "Contacts"->"No saved contacts";
                case "Quack"->storyQuery.isEmpty()?"No posts yet":"No matching posts";case "Mentions"->"No unread mentions";case "Messages"->"No conversations yet";default->"";
            };
            if(!empty.isEmpty())g.drawString(font,empty,x+(w-font.width(empty))/2,y+top+16,DuOsTheme.MUTED,false);
        }
        if(page.equals("Story")){
            int ph=storyPictureHeight(),pw=storyPictureWidth();
            g.fill(x+10,y+33,x+10+pw,y+33+ph,DuOsTheme.SURFACE);
            var preview=thumbs.get(asset);
            if(preview==null)thumbs.loadVisible(asset);else preview.cover(g,x+10,y+33,pw,ph);
            int by=compactStory()?y+33:y+35+ph,nameX=x+captionLeft();
            PhoneHeads.draw(g,str(selectedStory,"person"),str(selectedStory,"name"),nameX,by,12);
            g.drawString(font,font.plainSubstrByWidth(str(selectedStory,"name"),Math.max(1,x+w-nameX-26)),nameX+15,by+2,DuOsTheme.MINT,false);
            int count=selectedStory.has("commentCount")?selectedStory.get("commentCount").getAsInt():0;
            g.drawString(font,"Comments"+(count>0?" · "+count:""),x+10,y+storyCommentsTop(),DuOsTheme.PAPER,false);
            if(entries.isEmpty() && !readError && before==0){
                String latest=str(selectedStory,"latestComment");
                String empty=!latest.isEmpty()?str(selectedStory,"latestCommentBy")+" · "+latest:data.has("comments")?"No comments yet":"Loading comments…";
                g.drawString(font,font.plainSubstrByWidth(empty,w-21),x+10,y+top+1,DuOsTheme.MUTED,false);
            }
            DuOsTheme.cut(g,x+27,y+h-45,w-54,21,2,DuOsTheme.SURFACE);
        }else if(page.equals("Delete comment")){
            int pos=y+35;for(var line:font.split(Component.literal(str(selectedComment,"text")),w-20)){
                if(pos+font.lineHeight>y+h-49)break;
                g.drawString(font,line,x+10,pos,DuOsTheme.PAPER,false);pos+=font.lineHeight;
            }
        }
        if(page.equals("Message")||page.equals("Story")){
            var lines=detailText();
            int bodyY=detailBodyTop();
            if(page.equals("Message") && !selectedQuote.isEmpty()){
                g.fill(x+10,y+35,x+12,y+44,0xff83a8b2);
                g.drawString(font,font.plainSubstrByWidth(selectedQuote.replace('\n',' '),w-25),x+15,y+36,0xffa8bac0,false);
            }
            int shown=detailLines();
            if(lines.size()>shown){
                int track=shown*font.lineHeight,thumb=Math.max(5,track*shown/lines.size());
                int thumbY=y+bodyY+(track-thumb)*detailLine/(lines.size()-shown);
                g.fill(x+w-6,y+bodyY,x+w-4,y+bodyY+track,0xff484340);
                g.fill(x+w-6,thumbY,x+w-4,thumbY+thumb,ChatHudStyle.MUTED);
            }
            for(int i=0; i<shown && detailLine+i<lines.size();i++)
                g.drawString(font,lines.get(detailLine+i),x+captionLeft(),y+bodyY+i*font.lineHeight,hud()?ChatHudStyle.TEXT:DuOsTheme.PAPER,false);
        }
        if(page.equals("Cards")&&!Handset.cards.isEmpty())g.drawString(font,selectedText,x+12,y+36,DuOsTheme.PAPER,false);
        if(picture!=null){
            int tray=30;
            double scale=Math.min((w-22.0)/picW,(h-39.0-tray)/picH);
            pictureWidth=Math.max(1,(int)(picW*scale));pictureHeight=Math.max(1,(int)(picH*scale));
            pictureX=x+(w-pictureWidth)/2;pictureY=y+35+(h-39-tray-pictureHeight)/2;
            g.fill(x+8,y+32,x+w-8,y+h-tray-1,DuOsTheme.INK);
            g.renderOutline(pictureX-1,pictureY-1,pictureWidth+2,pictureHeight+2,DuOsTheme.LINE);
            g.blit(picture,pictureX,pictureY,pictureWidth,pictureHeight,0,0,picW,picH,picW,picH);
            if(!credit.isBlank()) g.drawString(font,font.plainSubstrByWidth("By "+credit,w-20),x+10,y+h-tray+1,DuOsTheme.MUTED,false);
            if(pickingCrop && sourceW>0 && sourceH>0){
                int x1=pictureX+Math.min(cropX,cropEndX)*pictureWidth/sourceW,y1=pictureY+Math.min(cropY,cropEndY)*pictureHeight/sourceH;
                int ww=Math.abs(cropX-cropEndX)*pictureWidth/sourceW,hh=Math.abs(cropY-cropEndY)*pictureHeight/sourceH;
                if(ww>1 && hh>1)g.renderOutline(x1,y1,ww,hh,0xffffe798);
            }
        }
        if(!page.equals("Home") && !(socialKeyboard()!=null && status.equals("Sent")) && (!status.isEmpty() || loading && System.nanoTime()-busySince>250_000_000L)){
            String notice=loading && System.nanoTime()-busySince>250_000_000L?progress:status;
            if(!hud()){
                g.drawString(font,font.plainSubstrByWidth(notice,w/2-23),x+10,y+h-14,0xffffdc9e,false);
            }else{
                int noticeY=page.equals("Conversation")?height-48:y+h-15;
                String shown=font.plainSubstrByWidth(notice,w-15);
                ChatHudStyle.panel(g,x+3,noticeY-2,font.width(shown)+8,13);
                g.drawString(font,shown,x+7,noticeY,0xffffcb80,false);
            }
        }
        if(viewport!=null)scrollButtons();
        super.render(g,mx,my,dt);
        if(hud() && page.equals("Conversation") && popupRow==null){
            for(var item:children()){
                var style=item instanceof NativeChatRow n?n.styleAt(mx,my):item instanceof PhoneRow r?r.styleAt(mx,my):null;
                if(style!=null && style.getHoverEvent()!=null){g.renderComponentHoverEffect(font,style,mx,my);break;}
            }
        }
        if(commandBar!=null)commandBar.suggestions.render(g,mx,my);
    }
}
