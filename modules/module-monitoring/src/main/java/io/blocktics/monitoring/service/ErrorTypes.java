package io.blocktics.monitoring.service;

/** Nombre corto de un error: la clase de su causa original, sin el mensaje (puede llevar datos personales). */
final class ErrorTypes {

    private static final int MAX_DEPTH = 20;

    private ErrorTypes() {}

    static String of(Throwable error) {
        Throwable root = error;
        for (int i = 0; i < MAX_DEPTH && root.getCause() != null && root.getCause() != root; i++) root = root.getCause();
        return shortName(root.getClass().getName());
    }

    static String shortName(String className) {
        return className.substring(className.lastIndexOf('.') + 1).replace('$', '.');
    }
}
