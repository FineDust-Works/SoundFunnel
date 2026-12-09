package com.soundfunnel.app;

import org.junit.Test;
import java.net.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class PcDiscoveryTest {
    @Test public void acceptsWindowsProtocolVector() {
        byte[] query=new byte[20];System.arraycopy("SFX1".getBytes(StandardCharsets.US_ASCII),0,query,0,4);
        String hex="0a075debc186f139312d9e27fabc95043b82206a431d174ab92bb917f8e9e827";
        byte[] response=Arrays.copyOf(query,52);
        for(int i=0;i<32;i++)response[20+i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);
        assertTrue(PcDiscovery.matches(response,query,"A1B2C3D4"));
    }
    static byte[] reply(byte[] query, String code) throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(code.getBytes(StandardCharsets.US_ASCII),"HmacSHA256"));
        byte[] response=Arrays.copyOf(query,52);System.arraycopy(mac.doFinal(query),0,response,20,32);return response;
    }
    @Test public void rejectsOtherPcStaleReplyAndMalformedResponse() throws Exception {
        byte[] query=PcDiscovery.query(), valid=reply(query,"A1B2C3D4");
        assertTrue(PcDiscovery.matches(valid,query,"A1B2C3D4"));
        assertFalse(PcDiscovery.matches(valid,query,"00000000"));
        assertFalse(PcDiscovery.matches(valid,PcDiscovery.query(),"A1B2C3D4"));
        assertFalse(PcDiscovery.matches(Arrays.copyOf(valid,51),query,"A1B2C3D4"));
        valid[51]^=1;assertFalse(PcDiscovery.matches(valid,query,"A1B2C3D4"));
    }
    @Test public void discoversUdpSourceOnlyAfterMatchingPairingCode() throws Exception {
        try(DatagramSocket server=new DatagramSocket(0,InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(3000);
            var responder=java.util.concurrent.CompletableFuture.runAsync(()->{
                try {
                    DatagramPacket request=new DatagramPacket(new byte[128],128); server.receive(request);
                    byte[] query=Arrays.copyOf(request.getData(),request.getLength());
                    for(String code:new String[]{"FFFFFFFF","A1B2C3D4"}) {
                        byte[] response=reply(query,code);
                        server.send(new DatagramPacket(response,response.length,request.getSocketAddress()));
                    }
                }catch(Exception ex){throw new RuntimeException(ex);}
            });
            assertEquals("127.0.0.1",PcDiscovery.find("A1B2C3D4",()->true,List.of(InetAddress.getByName("127.0.0.1")),server.getLocalPort()));
            responder.get(4,java.util.concurrent.TimeUnit.SECONDS);
        }
    }
    @Test public void cancellationDoesNotWaitForDiscoveryTimeout() throws Exception {
        assertNull(PcDiscovery.find("A1B2C3D4",()->false,List.of(InetAddress.getByName("127.0.0.1")),45782));
    }
}
