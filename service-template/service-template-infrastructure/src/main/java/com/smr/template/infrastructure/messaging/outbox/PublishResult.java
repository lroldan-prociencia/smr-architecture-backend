package com.smr.template.infrastructure.messaging.outbox;

/** Resultado de publicar un registro del outbox. */
public sealed interface PublishResult {

    String eventId();

    /** El broker confirmó ({@code ack}) y, si era {@code mandatory}, lo enrutó. */
    record Confirmed(String eventId) implements PublishResult {
    }

    /**
     * No se confirmó: {@code nack}, sin confirmación a tiempo, devuelto sin ruta o error al enviar.
     *
     * @param reason motivo técnico resumido, sin datos personales
     */
    record Rejected(String eventId, String reason) implements PublishResult {
    }
}
