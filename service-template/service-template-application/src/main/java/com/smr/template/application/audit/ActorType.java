package com.smr.template.application.audit;

/** Quién hace la operación auditada (glosario: {@code ActorType}). */
public enum ActorType {
    /** Persona autenticada con un token de usuario de Cognito. */
    USER,
    /** Otra API con un token {@code client_credentials}, o un consumidor de mensajes. */
    SERVICE,
    /** Tarea programada de la propia API. */
    SYSTEM
}
