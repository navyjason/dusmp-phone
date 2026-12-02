package net.dusmp.phone;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import java.util.function.IntBinaryOperator;
import javax.imageio.ImageIO;
import javax.imageio.stream.ImageInputStream;

/** Only the two face squares from the public player skin are retained. Pixel order is Minecraft's ABGR. */
record HeadPortrait(boolean custom,String source,int side,int[] pixels) {
    private static final int MAGIC=0x44484631;
    static HeadPortrait sample(boolean custom,String source,int width,int height,IntBinaryOperator pixel){
        if(width<64 || width>4096 || (height!=width && height*2!=width))return null;
        int n=Math.min(32,width/8),area=width/8;
        boolean opaqueLegacy=!custom && height*2==width;
        if(opaqueLegacy){
            for(int y=0;y<height && opaqueLegacy;y++)for(int x=width/2;x<width;x++)
                if((pixel.applyAsInt(x,y)>>>24)<128){opaqueLegacy=false;break;}
        }
        int[] out=new int[n*n];
        for(int y=0;y<n;y++)for(int x=0;x<n;x++){
            int u=(2*x+1)*area/(2*n),v=(2*y+1)*area/(2*n);
            int base=pixel.applyAsInt(area+u,area+v);
            int hat=opaqueLegacy?0:pixel.applyAsInt(5*area+u,area+v);
            out[y*n+x]=over(custom?base:base|0xff000000,hat);
        }
        return new HeadPortrait(custom,source,n,out);
    }
    private static int over(int base,int layer){
        int a=layer>>>24,b=base>>>24;
        if(a==0)return base;
        if(a==255 || b==0)return layer;
        int weight=a*255+b*(255-a),result=((weight+127)/255)<<24;
        for(int shift=0;shift<24;shift+=8){
            int fg=layer>>>shift&255,bg=base>>>shift&255;
            result|=((fg*a*255+bg*b*(255-a)+weight/2)/weight)<<shift;
        }
        return result;
    }
    static HeadPortrait vanilla(String source,File file)throws IOException{
        if(file==null || !file.isFile() || file.length()>512*1024)return null;
        try(ImageInputStream stream=ImageIO.createImageInputStream(file)){
            if(stream==null)return null;
            var readers=ImageIO.getImageReaders(stream);
            if(!readers.hasNext())return null;
            var reader=readers.next();
            try{
                reader.setInput(stream);
                if(!"png".equalsIgnoreCase(reader.getFormatName()) || reader.getWidth(0)!=64
                        || reader.getHeight(0)!=32 && reader.getHeight(0)!=64)return null;
                BufferedImage img=reader.read(0);
                return sample(false,source,img.getWidth(),img.getHeight(),(x,y)->{
                    int v=img.getRGB(x,y);
                    return (v&0xff00ff00)|((v&255)<<16)|((v>>>16)&255);
                });
            }finally{reader.dispose();}
        }
    }
    boolean same(HeadPortrait other){
        return other!=null && custom==other.custom && side==other.side && source.equals(other.source)
                && Arrays.equals(pixels,other.pixels);
    }
    static HeadPortrait load(Path path)throws IOException{
        if(!Files.isRegularFile(path) || Files.size(path)>4608)return null;
        try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))){
            if(in.readInt()!=MAGIC)return null;
            boolean custom=in.readBoolean();int side=in.readUnsignedByte();
            if(side<8 || side>32)return null;
            String source=in.readUTF();if(source.length()>256)return null;
            int[] pixels=new int[side*side];
            for(int i=0;i<pixels.length;i++)pixels[i]=in.readInt();
            return in.read()==-1?new HeadPortrait(custom,source,side,pixels):null;
        }
    }
    void save(Path path)throws IOException{
        Files.createDirectories(path.getParent());
        Path temp=Files.createTempFile(path.getParent(),".duos-head-",".tmp");
        try{
            try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))){
                out.writeInt(MAGIC);out.writeBoolean(custom);out.writeByte(side);out.writeUTF(source);
                for(int pixel:pixels)out.writeInt(pixel);
            }
            try{Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException unavailable){Files.move(temp,path,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(temp);}
    }
}
