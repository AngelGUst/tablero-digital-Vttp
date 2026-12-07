package com.tuorg.vtt.files;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Almacenamiento compatible con S3 (Garage). Prefijo {@code vtt.storage}. */
@ConfigurationProperties("vtt.storage")
public record StorageProperties(String url, String region, String accessKey, String secretKey, String bucket) {}
