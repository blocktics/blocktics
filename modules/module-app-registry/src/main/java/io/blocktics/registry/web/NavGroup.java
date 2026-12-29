package io.blocktics.registry.web;

import io.blocktics.platform.app.NavContribution;

import java.util.List;

/** Grupo plegable de entradas de "Gestión del Sitio" (ADR-0056). */
public record NavGroup(String name, List<NavContribution> items) {

    /** Si alguna entrada del grupo corresponde a la URI actual (el grupo se muestra abierto). */
    public boolean anyActive(String uri) {
        return items.stream().anyMatch(n -> n.isActiveFor(uri));
    }
}
