package net.dusmp.phone;

import com.mojang.blaze3d.platform.NativeImage;
import me.chrr.camerapture.util.ImageUtil;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Arrays;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

/** Uses the packaged Media and PhotoTextures bytecode. The runner supplies its headless render callback queue. */
public final class ClientMediaCheck {
    public static final BlockingQueue<Runnable> render = new LinkedBlockingQueue<>();
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    private static void dispatch() throws Exception {
        Runnable task=render.poll(5,TimeUnit.SECONDS);
        require(task!=null,"Missing render callback");task.run();
    }
    private static BufferedImage pattern(int width,int height,int seed){
        var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        int[] row=new int[width];
        for(int y=0;y<height;y++){
            for(int x=0;x<width;x++)row[x]=((x/6+seed)&255)<<16|((y/4+seed)&255)<<8|((x/8^y/8^seed)&255);
            image.setRGB(0,y,width,1,row,0,width);
        }
        return image;
    }
    private static void decodeBurst(int size,int count)throws Exception{
        var times=new long[count];
        int x=size/3,y=size/2;long payload=0;
        for(int i=0;i<count;i++){
            var png=new ByteArrayOutputStream();
            var input=pattern(size,size,i);
            require(ImageIO.write(input,"PNG",png),"Missing PNG writer");
            String encoded=Base64.getEncoder().encodeToString(png.toByteArray());
            payload+=png.size();
            int rgb=input.getRGB(x,y);
            int expectedAbgr=0xff000000|(rgb&255)<<16|(rgb&0xff00)|((rgb>>>16)&255);
            long start=System.nanoTime();AtomicInteger ready=new AtomicInteger();
            PhotoTextures.decode(encoded,()->true,image->{
                try(image){
                    require(image.getWidth()==size && image.getHeight()==size,"Decoder returned placeholder dimensions");
                    require(image.getPixelRGBA(x,y)==expectedAbgr,"Wrong decoded image pixels");ready.incrementAndGet();
                }
            },()->{throw new AssertionError("Valid image was refused");});
            dispatch();require(ready.get()==1,"Missing or duplicate image");
            times[i]=System.nanoTime()-start;
        }
        Arrays.sort(times);
        System.out.printf(java.util.Locale.ROOT,"PNG %dx%d distinct=%d checked=%d encodedBytes=%d p50Ms=%.3f p95Ms=%.3f%n",size,size,count,count,payload,times[count/2]/1e6,times[(count*95+99)/100-1]/1e6);
    }
    private static void camera(int count)throws Exception{
        var encoder=Media.class.getDeclaredMethod("encodePhoto",NativeImage.class);encoder.setAccessible(true);
        var elapsed=new long[count];long totalBytes=0;
        for(int i=0;i<count;i++){
            var source=pattern(1920,1080,i*7);
            try(var frame=ImageUtil.toNativeImage(source)){
                long start=System.nanoTime();
                byte[] bytes=(byte[])encoder.invoke(null,frame);
                elapsed[i]=System.nanoTime()-start;
                Path stored=Path.of("capture-"+i+".webp");Files.write(stored,bytes);totalBytes+=bytes.length;
                require(Arrays.equals(StillImages.read(stored),bytes),"Import changed camera bytes");
                var decoded=ImageUtil.decodeImageFromWebP(bytes);
                require(decoded.getWidth()==1440 && decoded.getHeight()==810,"Missing or incorrectly clipped photo");
                int sample=decoded.getRGB(720,405),reference=source.getRGB(960,540);
                for(int bit:new int[]{0,8,16})require(Math.abs(((sample>>>bit)&255)-((reference>>>bit)&255))<18,"Camera lost scene color");
            }
        }
        Arrays.sort(elapsed);System.out.printf(java.util.Locale.ROOT,"Camerapture 1920x1080 to 1440x810 distinct=%d decoded=%d encodedBytes=%d p50Ms=%.3f maxMs=%.3f%n",count,count,totalBytes,elapsed[count/2]/1e6,elapsed[count-1]/1e6);
    }
    private static void saturatedDecoder()throws Exception{
        var f=PhotoTextures.class.getDeclaredField("workers");f.setAccessible(true);
        var pool=(ThreadPoolExecutor)f.get(null);
        var release=new CountDownLatch(1);
        var running=new CountDownLatch(2);
        Runnable occupy=()->{running.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}};
        try{
            var first=new CountDownLatch(1);
            pool.execute(()->{first.countDown();occupy.run();});
            require(first.await(2,TimeUnit.SECONDS),"Primary decoder did not start");
            for(int i=0;i<9;i++)pool.execute(occupy);
            require(running.await(2,TimeUnit.SECONDS) && pool.getQueue().size()==8,"Did not fill production decoder");
            var refused=new AtomicInteger();
            PhotoTextures.decode("iVBORw0KGgo=",()->true,img->{try(img){throw new AssertionError("Unadmitted work completed");}},refused::incrementAndGet);
            require(refused.get()==1,"Missing saturation failure callback");
            System.out.println("Release 1.8.0 decoder capacity: 2 workers + 8 queued; an 11th decode gets the same generic failure callback used for corrupt input.");
        }finally{release.countDown();}
    }
    public static void main(String[] args)throws Exception{
        if(args[0].equals("camera")){camera(12);return;}
        var failed=new AtomicInteger();
        PhotoTextures.decode("!bad base64",()->true,img->{try(img){throw new AssertionError("Corruption accepted");}},failed::incrementAndGet);
        dispatch();require(failed.get()==1,"Corruption silently ignored");
        decodeBurst(192,96);decodeBurst(832,24);saturatedDecoder();
    }
}
