package com.tuorg.vtt;

import org.springframework.context.annotation.Import;

/** Punto de importación público de la infraestructura de test (Postgres real + almacén falso). */
@Import({TestcontainersConfiguration.class, TestStorageConfig.class})
public class TestcontainersConfigurationHolder {
}
