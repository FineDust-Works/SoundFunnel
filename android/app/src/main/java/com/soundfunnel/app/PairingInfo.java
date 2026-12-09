package com.soundfunnel.app;

import java.net.URI;
import java.util.*;

final class PairingInfo {
    final String host, code;
    PairingInfo(String host, String code) {
        if (!validAddress(host) || !code.matches("[0-9A-F]{8}")) throw new IllegalArgumentException("PC 주소 또는 연결 코드 오류");
        this.host = host; this.code = code;
    }
    static PairingInfo parse(String value) throws Exception {
        if (value == null || value.length() > 256) throw new IllegalArgumentException("QR 크기 오류");
        URI uri = new URI(value);
        if (!"soundfunnel".equals(uri.getScheme()) || !"connect".equals(uri.getHost())
            || uri.getPort() != -1 || uri.getUserInfo() != null || uri.getFragment() != null
            || !"".equals(uri.getPath()) || uri.getRawQuery() == null) throw new IllegalArgumentException("SoundFunnel QR이 아닙니다");
        Map<String,String> fields = new HashMap<>();
        for (String field : uri.getRawQuery().split("&", -1)) {
            String[] pair = field.split("=", -1);
            if (pair.length != 2 || fields.put(pair[0], pair[1]) != null) throw new IllegalArgumentException("중복된 QR 항목");
        }
        if (fields.size() != 4 || !"1".equals(fields.get("v")) || !"45781".equals(fields.get("port")))
            throw new IllegalArgumentException("지원하지 않는 QR 버전");
        return new PairingInfo(fields.getOrDefault("host", ""), fields.getOrDefault("code", ""));
    }
    static boolean validAddress(String value) {
        if (value == null) return false;
        String[] parts = value.split("\\.", -1); if (parts.length != 4) return false;
        for (String part : parts) if (!part.matches("[0-9]{1,3}") || Integer.parseInt(part) > 255) return false;
        int first = Integer.parseInt(parts[0]);
        return first > 0 && first < 224 && first != 127;
    }
}
