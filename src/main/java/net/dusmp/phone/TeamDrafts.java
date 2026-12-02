package net.dusmp.phone;

import java.util.HashMap;
import java.util.Map;

/** Unsent team text and attachments remain bound to the membership under which they were chosen. */
final class TeamDrafts {
    record Draft(String text,String attachment,String reply,String quote) {
        static final Draft EMPTY=new Draft("","","","");
        boolean hasContent(){return !text.isEmpty() || !attachment.isEmpty() || !reply.isEmpty();}
    }
    private final Map<String,Draft> saved=new HashMap<>();
    private final Map<String,String> names=new HashMap<>();
    private String recent="";
    Draft get(String key){return saved.getOrDefault(key,Draft.EMPTY);}
    String initial(String current){return get(recent).hasContent()?recent:current;}
    void select(String key){recent=key;}
    void rememberName(String key,String name){if(!key.isEmpty() && !name.isBlank())names.put(key,name);}
    String label(String key){
        if(key.isEmpty())return "No team";
        String id=key.startsWith("team:")?key.substring(5):key;
        return names.getOrDefault(key,"Team "+id.substring(0,Math.min(8,id.length())));
    }
    void save(String key,Draft draft){
        if(key.isEmpty())return;
        if(draft.hasContent()){saved.put(key,draft);recent=key;}
        else {saved.remove(key);if(recent.equals(key))recent="";}
    }
    void move(String from,String to){
        Draft source=get(from);
        if(to.isEmpty() || get(to).hasContent())throw new IllegalStateException("Target team already has a draft");
        save(from,Draft.EMPTY);
        save(to,new Draft(source.text,source.attachment,"",""));
    }
    void clear(){saved.clear();names.clear();recent="";}
}
