package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.util.Locale;

final class ClipLength {
    static int from(JsonObject row,String field){return row.has(field) && !row.get(field).isJsonNull()?row.get(field).getAsInt():0;}
    static String time(int ms){
        int seconds=Math.clamp((ms+999)/1000,0,60);
        return String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);
    }
    static String label(String label,int ms){return ms>0?label+" · "+time(ms):label;}
    static String body(String text,int ms){
        String title=label("▶ Voice clip",ms);
        return text.isBlank()?title:title+"\n"+text;
    }
}
