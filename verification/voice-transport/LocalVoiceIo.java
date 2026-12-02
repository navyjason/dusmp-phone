package net.dusmp.phone;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.*;
import java.util.Arrays;
import java.util.UUID;

/** Boundary adapters for the test world and loopback datagram endpoints. */
public final class LocalVoiceIo {
    interface Answers { Object call(Method method,Object[] args) throws Throwable; }
    static <T> T host(Class<T> type,Answers answers) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(self,m,args)->{
            if(m.getDeclaringClass()==Object.class)return switch(m.getName()){
                case "hashCode" -> System.identityHashCode(self);
                case "equals" -> self==args[0];
                default -> type.getSimpleName()+"@"+System.identityHashCode(self);
            };
            Object value=answers.call(m,args);
            if(value!=null || !m.getReturnType().isPrimitive())return value;
            if(m.getReturnType()==boolean.class)return false;
            if(m.getReturnType()==void.class)return null;
            if(m.getReturnType()==long.class)return 0L;
            return 0;
        }));
    }
    static DatagramSocket bind() throws Exception {return new DatagramSocket(0,InetAddress.getLoopbackAddress());}
    static void send(DatagramSocket from,int port,byte[] bytes) throws Exception {
        from.send(new DatagramPacket(bytes,bytes.length,InetAddress.getLoopbackAddress(),port));
    }
    static byte[] read(DatagramSocket socket,int timeout) throws Exception {
        socket.setSoTimeout(timeout);
        var buffer=new byte[4096];var packet=new DatagramPacket(buffer,buffer.length);
        try{socket.receive(packet);}catch(SocketTimeoutException empty){return null;}
        if(!packet.getAddress().isLoopbackAddress())throw new AssertionError("Expected loopback");
        return Arrays.copyOf(buffer,packet.getLength());
    }
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
}
