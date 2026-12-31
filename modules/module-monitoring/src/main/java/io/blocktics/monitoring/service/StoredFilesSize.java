package io.blocktics.monitoring.service;

/** Lo implementa un almacenamiento de archivos que sabe cuánto ocupa. Puede tardar: no se llama desde una petición. */
public interface StoredFilesSize {

    long storedBytes();
}
