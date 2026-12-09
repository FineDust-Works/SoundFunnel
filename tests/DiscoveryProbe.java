package com.soundfunnel.app;

import java.net.Socket;
import java.io.DataInputStream;
import java.nio.charset.StandardCharsets;

// Run on a LAN host against the deployed Windows sender; do not log the pairing code.
public final class DiscoveryProbe {
    public static void main(String[] args) throws Exception {
        String code=System.getenv("SOUNDFUNNEL_TEST_CODE");
        String found=PcDiscovery.find(code,()->true);
        if(found==null)throw new AssertionError("No matching PC found by broadcast");
        try(Socket socket=new Socket()) {
            socket.connect(new java.net.InetSocketAddress(found,45781),3000);socket.setSoTimeout(5000);
            socket.getOutputStream().write(("SFU1"+code+"\n").getBytes(StandardCharsets.US_ASCII));
            DataInputStream input=new DataInputStream(socket.getInputStream());
            byte[] magic=new byte[4];input.readFully(magic);
            if(!"SFU1".equals(new String(magic,StandardCharsets.US_ASCII)))throw new AssertionError("TCP authentication failed");
            int size=input.readInt();if(size<1||size>8192)throw new AssertionError("Invalid metadata size");
            byte[] metadata=new byte[size];input.readFully(metadata);
            if(!new String(metadata,StandardCharsets.UTF_8).contains("0.7.0"))throw new AssertionError("Unexpected release");
        }
        System.out.println("PASS: Android discovery code found PC via LAN broadcast at "+found+" and authenticated TCP update 0.7.0");
    }
}
