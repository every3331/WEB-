package com.dongjian.service;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 诊断同题缓存：10 分钟 / 最多 200 条，单实例内存态。
 * 对应旧版 web/lib/server/cache.ts。
 */
@Service
public class CacheService {

    private static final long TTL_MS = 10 * 60 * 1000L;
    private static final int MAX_ENTRIES = 200;

    private static final class Entry {
        final long at;
        final Map<String, Object> value;

        Entry(long at, Map<String, Object> value) {
            this.at = at;
            this.value = value;
        }
    }

    private final Map<String, Entry> store = new HashMap<>();

    /** 对应 hashKey(...parts)：sha256(parts.join("\u0000")) 十六进制前 32 位。 */
    public static String hashKey(String... parts) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(String.join("\u0000", parts).getBytes(StandardCharsets.UTF_8));
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.substring(0, 32);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public synchronized Map<String, Object> get(String key) {
        Entry hit = store.get(key);
        if (hit == null) {
            return null;
        }
        if (System.currentTimeMillis() - hit.at > TTL_MS) {
            store.remove(key);
            return null;
        }
        return hit.value;
    }

    public synchronized void set(String key, Map<String, Object> value) {
        store.put(key, new Entry(System.currentTimeMillis(), value));
        if (store.size() > MAX_ENTRIES) {
            String oldestKey = null;
            long oldestAt = Long.MAX_VALUE;
            for (Map.Entry<String, Entry> e : store.entrySet()) {
                if (e.getValue().at < oldestAt) {
                    oldestAt = e.getValue().at;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey != null) {
                store.remove(oldestKey);
            }
        }
    }

    public synchronized int size() {
        return store.size();
    }

    public static Map<String, Object> copy(Map<String, Object> source) {
        return new LinkedHashMap<>(source);
    }
}
