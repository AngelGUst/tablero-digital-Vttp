package com.tuorg.vtt;

import org.springframework.context.annotation.Import;

/** Punto de importación público de la configuración de Testcontainers para tests en subpaquetes. */
@Import(TestcontainersConfiguration.class)
public class TestcontainersConfigurationHolder {
}
