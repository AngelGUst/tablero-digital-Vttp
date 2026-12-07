package com.tuorg.vtt.files;

/** Abstracción del almacén de objetos: permite cambiar de Garage a otro sin tocar el dominio. */
public interface AssetStorage {

    /** Guarda el objeto. Los archivos son inmutables (la clave incluye el hash), así que se cachean sin límite. */
    void put(String key, byte[] content, String contentType);

    void delete(String key);
}
