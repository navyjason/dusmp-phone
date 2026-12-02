package net.dusmp.phone;

import java.net.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** The test intercepts the HTTP request and speaker sink without changing the shipped archive. */
final class NoteTestLoader extends URLClassLoader {
    NoteTestLoader(URL[] urls){super(urls,ClassLoader.getPlatformClassLoader());}
    @Override protected Class<?> findClass(String name)throws ClassNotFoundException{
        if(!name.equals("net.dusmp.phone.PhoneScreen") && !name.equals("net.dusmp.phone.Media"))return super.findClass(name);
        var path=name.replace('.','/')+".class";
        try(var in=findResource(path).openStream()){
            var node=new ClassNode();new ClassReader(in.readAllBytes()).accept(node,0);
            boolean screen=name.endsWith(".PhoneScreen");
            var method=node.methods.stream().filter(m->m.name.equals(screen?"voiceRequest":"audio")).findFirst().orElseThrow();
            method.instructions.clear();method.localVariables=null;method.tryCatchBlocks.clear();
            for(int i=0;i<(screen?3:1);i++)method.instructions.add(new VarInsnNode(ALOAD,screen?i+1:i));
            method.instructions.add(new MethodInsnNode(INVOKESTATIC,"net/dusmp/phone/NoteBoundary",screen?"serve":"audio",method.desc,false));
            method.instructions.add(new InsnNode(RETURN));
            var writer=new ClassWriter(ClassWriter.COMPUTE_MAXS);node.accept(writer);byte[] bytes=writer.toByteArray();
            return defineClass(name,bytes,0,bytes.length);
        }catch(Exception ex){throw new ClassNotFoundException(name,ex);}
    }
}
