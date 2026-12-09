package com.soundfunnel.app;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class PcDiscovery {
    static final int PORT = 45782;
    static byte[] query() {
        byte[] bytes = new byte[20]; new SecureRandom().nextBytes(bytes);
        System.arraycopy("SFX1".getBytes(StandardCharsets.US_ASCII), 0, bytes, 0, 4); return bytes;
    }
    static boolean matches(byte[] response, byte[] query, String code) {
        if (response.length != 52 || query.length != 20 || !code.matches("[0-9A-F]{8}")) return false;
        if (!MessageDigest.isEqual(Arrays.copyOf(response, 20), query)) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(code.getBytes(StandardCharsets.US_ASCII), "HmacSHA256"));
            return MessageDigest.isEqual(mac.doFinal(query), Arrays.copyOfRange(response, 20, 52));
        } catch (GeneralSecurityException ex) { return false; }
    }
    static String find(String code, BooleanSupplier keepSearching) throws IOException {
        Set<InetAddress> targets = new LinkedHashSet<>();
        targets.add(InetAddress.getByName("255.255.255.255"));
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        if (interfaces != null) for (NetworkInterface nic : Collections.list(interfaces)) {
            if (!nic.isUp() || nic.isLoopback()) continue;
            for (InterfaceAddress address : nic.getInterfaceAddresses())
                if (address.getBroadcast() != null) targets.add(address.getBroadcast());
        }
        return find(code, keepSearching, targets, PORT);
    }
    static String find(String code, BooleanSupplier keepSearching, Collection<InetAddress> targets, int port) throws IOException {
        byte[] query = query();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true); socket.setSoTimeout(200);
            long start = System.nanoTime(), nextSend = start;
            while (keepSearching.getAsBoolean() && System.nanoTime() - start < 2_000_000_000L) {
                long now = System.nanoTime();
                if (now >= nextSend) {
                    for (InetAddress target : targets) {
                        try { socket.send(new DatagramPacket(query, query.length, target, port)); }
                        catch (IOException ignored) { /* Another interface can still work. */ }
                    }
                    nextSend = now + 600_000_000L;
                }
                DatagramPacket packet = new DatagramPacket(new byte[128], 128);
                try { socket.receive(packet); } catch (SocketTimeoutException ignored) { continue; }
                if (packet.getPort() == port && packet.getAddress() instanceof Inet4Address
                    && matches(Arrays.copyOf(packet.getData(), packet.getLength()), query, code))
                    return packet.getAddress().getHostAddress();
            }
        }
        return null;
    }
}
