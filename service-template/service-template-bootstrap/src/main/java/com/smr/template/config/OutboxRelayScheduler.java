package com.smr.template.config;

import com.smr.template.infrastructure.messaging.outbox.OutboxRelay;
import com.smr.template.infrastructure.messaging.outbox.OutboxRelayProperties;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;

/**
 * Ejecuta los relays del outbox en cada instancia (ADR-011 §3.6): un ciclo cada {@code poll-interval} y, por cada
 * tabla de salida ({@code outbox_events} y {@code audit_outbox}), otro lote sin esperar mientras venga lleno. Al apagar deja de tomar lotes y espera a que termine el que está en curso; se
 * detiene después del apagado ordenado del servidor web, así que también publica lo que dejaron las últimas peticiones.
 */
@Slf4j
public class OutboxRelayScheduler implements SmartLifecycle {

    /** Menor que la fase del apagado ordenado del servidor web: se detiene después de él. */
    static final int PHASE = SmartLifecycle.DEFAULT_PHASE - 4096;

    private final List<OutboxRelay> relays;
    private final OutboxRelayProperties properties;
    private volatile ScheduledExecutorService executor;
    private volatile boolean running;

    public OutboxRelayScheduler(List<OutboxRelay> relays, OutboxRelayProperties properties) {
        this.relays = List.copyOf(relays);
        this.properties = properties;
    }

    @Override
    public void start() {
        executor = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("outbox-relay").factory());
        running = true;
        long delay = properties.pollInterval().toMillis();
        executor.scheduleWithFixedDelay(this::drain, delay, delay, TimeUnit.MILLISECONDS);
        log.info("Outbox relay started batchSize={} pollInterval={}", properties.batchSize(), properties.pollInterval());
    }

    @Override
    public void stop() {
        running = false;
        executor.shutdown();
        try {
            long wait = properties.confirmTimeout().plusSeconds(5).toMillis();
            if (!executor.awaitTermination(wait, TimeUnit.MILLISECONDS)) {
                log.warn("Outbox relay did not finish its batch before shutdown; it will be published again");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
        log.info("Outbox relay stopped");
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return PHASE;
    }

    /**
     * Un error (base o broker caídos) no detiene el planificador ni a los demás relays: el siguiente ciclo lo vuelve a
     * intentar.
     */
    void drain() {
        for (OutboxRelay relay : relays) {
            try {
                while (running && relay.relayBatch() == properties.batchSize()) {
                    // lote lleno: quedan pendientes, otro ciclo sin esperar
                }
            } catch (RuntimeException e) {
                log.warn("Outbox relay cycle failed: {}", e.getClass().getSimpleName(), e);
            }
        }
    }
}
