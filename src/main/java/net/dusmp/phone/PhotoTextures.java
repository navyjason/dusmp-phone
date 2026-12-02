package net.dusmp.phone;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.util.Base64;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;

final class PhotoTextures {
    private static final Executor workers=new ThreadPoolExecutor(1,2,20,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8),Thread.ofPlatform().daemon().name("DuSMP image decoder-",0).factory());
    static void decode(String encoded,BooleanSupplier visible,Consumer<NativeImage> ready,Runnable failed){
        try {
            workers.execute(()->{
                try {
                    var stream=new java.io.ByteArrayInputStream(Base64.getDecoder().decode(encoded));
                    NativeImage image=NativeImage.read(stream);
                    Handset.mc.execute(()->{if(visible.getAsBoolean())ready.accept(image);else image.close();});
                }catch(IOException|RuntimeException invalid){Handset.mc.execute(()->{if(visible.getAsBoolean())failed.run();});}
            });
        }catch(RejectedExecutionException full){failed.run();}
    }
}
