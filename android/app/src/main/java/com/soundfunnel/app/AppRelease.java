package com.soundfunnel.app;

import org.json.JSONObject;

final class AppRelease {
    final long code, size;
    final String version, sha256;
    AppRelease(String json) throws Exception {
        JSONObject value = new JSONObject(json);
        code = value.getLong("versionCode"); size = value.getLong("size");
        version = value.getString("versionName"); sha256 = value.getString("sha256");
        if (code <= 0 || size <= 0 || size > 50L * 1024 * 1024
            || !version.matches("[0-9]+\\.[0-9]+\\.[0-9]+") || !sha256.matches("[a-f0-9]{64}"))
            throw new IllegalArgumentException("올바르지 않은 업데이트 정보");
    }
    static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        for (byte b : bytes) result.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return result.toString();
    }
}
