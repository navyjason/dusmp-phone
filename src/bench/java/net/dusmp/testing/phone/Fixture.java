package net.dusmp.testing.phone;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLPaths;

/** Present only in the opt-in benchmark companion. */
public final class Fixture {
    public record Sink(URI endpoint,String token,Path script){}
    public static final Sink sink=read();
    private static final Set<String> dolls=ConcurrentHashMap.newKeySet();
    private static Sink read(){
        Path config=FMLPaths.CONFIGDIR.get().resolve("dusmp-phone-benchmark.properties");
        if(!Files.isRegularFile(config))return null;
        var properties=new Properties();
        try(var in=Files.newBufferedReader(config)){
            properties.load(in);
            URI endpoint=URI.create(properties.getProperty("endpoint",""));
            String token=properties.getProperty("token","");
            if(!"http".equals(endpoint.getScheme()) || !"127.0.0.1".equals(endpoint.getHost()) ||
                    !"/v1/phone".equals(endpoint.getPath()) || endpoint.getPort()<=0 || endpoint.getUserInfo()!=null ||
                    endpoint.getQuery()!=null || endpoint.getFragment()!=null || !token.matches("[a-f0-9]{48}"))
                throw new IllegalStateException("Invalid isolated phone benchmark configuration");
            return new Sink(endpoint,token,config.resolveSibling("dusmp-phone-benchmark.json"));
        }catch(java.io.IOException e){throw new IllegalStateException("Cannot read isolated phone benchmark configuration",e);}
    }
    public static boolean actor(ServerPlayer player){return sink!=null && PhoneBenchmark.eligible(player);}
    public static void register(ServerPlayer player){
        if(sink==null)return;
        String name=player.getGameProfile().getName();
        if(actor(player))dolls.add(name);else dolls.remove(name);
    }
    public static boolean notice(Component c){
        if(sink==null || !(c.getContents() instanceof TranslatableContents t) || t.getArgs().length==0)return false;
        String key=t.getKey();
        if(!(key.equals("multiplayer.player.joined") || key.equals("multiplayer.player.joined.renamed") ||
                key.equals("multiplayer.player.left") || key.startsWith("chat.type.advancement.")))return false;
        Object name=t.getArgs()[0];return dolls.contains(name instanceof Component text?text.getString():String.valueOf(name));
    }
}
