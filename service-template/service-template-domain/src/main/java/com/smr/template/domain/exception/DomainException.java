package com.smr.template.domain.exception;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Excepción base de negocio del contexto acotado. Toda excepción de dominio debe heredar de esta
 * clase a través de su subtipo semántico y declarar un mensaje funcional claro en español.
 *
 * <p>Cada excepción concreta declara además su código de problema (ADR-016): texto estable en inglés y
 * {@code kebab-case} que describe la condición ({@code catalog-item-not-found}), sin estado HTTP ni URI.
 * Si no lo declara, la capa API usa el código común de respaldo de su subtipo semántico. Quitar,
 * renombrar o cambiar el subtipo de un código es un cambio incompatible del contrato.
 */
public abstract class DomainException extends RuntimeException {

    private static final Pattern PROBLEM_CODE = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    private final String problemCode;

    protected DomainException(String message) {
        super(message);
        this.problemCode = null;
    }

    protected DomainException(String message, Throwable cause) {
        super(message, cause);
        this.problemCode = null;
    }

    protected DomainException(String problemCode, String message) {
        super(message);
        if (problemCode == null || !PROBLEM_CODE.matcher(problemCode).matches()) {
            throw new IllegalArgumentException("El código de problema debe estar en kebab-case.");
        }
        this.problemCode = problemCode;
    }

    /** Código de problema propio de la excepción, o vacío si usa el respaldo de su subtipo semántico. */
    public Optional<String> problemCode() {
        return Optional.ofNullable(problemCode);
    }
}
