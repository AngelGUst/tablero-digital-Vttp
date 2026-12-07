package com.tuorg.vtt;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import com.tuorg.vtt.files.AssetStorage;

/** Almacén en memoria para los tests: no hace falta Garage. */
@TestConfiguration(proxyBeanMethods = false)
public class TestStorageConfig {

    public record Stored(byte[] content, String contentType) {}

    public static final Map<String, Stored> OBJECTS = new ConcurrentHashMap<>();

    @Bean
    @Primary
    AssetStorage fakeStorage() {
        return new AssetStorage() {
            @Override public void put(String key, byte[] content, String contentType) { OBJECTS.put(key, new Stored(content, contentType)); }
            @Override public void delete(String key) { OBJECTS.remove(key); }
        };
    }
}
