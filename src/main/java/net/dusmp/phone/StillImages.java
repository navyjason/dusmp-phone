package net.dusmp.phone;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

final class StillImages {
    static final int LIMIT=2_800_000;

    static boolean supportedName(Path path){
        String name=path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".png") || name.endsWith(".jpeg") || name.endsWith(".jpg") || name.endsWith(".webp");
    }

    static byte[] read(Path path) throws IOException {
        if(!Files.isRegularFile(path))throw new IOException("Choose a regular image file");
        if(Files.size(path)>LIMIT)throw new IOException("Image exceeds 2.8 MB");
        byte[] bytes;
        try(var file=Files.newInputStream(path)){bytes=file.readNBytes(LIMIT+1);}
        if(bytes.length>LIMIT)throw new IOException("Image exceeds 2.8 MB");
        if(!starts(bytes,0,137,80,78,71,13,10,26,10) && !starts(bytes,0,255,216,255)
                && !(starts(bytes,0,82,73,70,70) && starts(bytes,8,87,69,66,80)))
            throw new IOException("Choose a still PNG, JPEG or WebP");
        return bytes; // The service validates dimensions, decodes and rejects animated inputs.
    }

    private static boolean starts(byte[] bytes,int offset,int... signature){
        if(offset+signature.length>bytes.length)return false;
        for(int i=0;i<signature.length;i++)if((bytes[offset+i]&255)!=signature[i])return false;
        return true;
    }
}
