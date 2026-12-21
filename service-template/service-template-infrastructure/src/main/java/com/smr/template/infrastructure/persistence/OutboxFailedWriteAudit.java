package com.smr.template.infrastructure.persistence;

import com.smr.template.application.audit.AuditContext;
import com.smr.template.application.audit.FailedWriteAudit;
import com.smr.template.application.audit.FailedWriteRequest;
import com.smr.template.infrastructure.audit.AuditMessageFactory;
import com.smr.template.infrastructure.audit.UuidV7;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Adaptador de {@link FailedWriteAudit} (ADR-026 §3.5.2). La petición ya se revirtió, por eso el
 * {@code WRITE_REQUEST} va en una transacción corta propia, en un hilo virtual fuera de la respuesta y detrás del
 * bulkhead {@value #BULKHEAD} (sin espera), que acota su uso del pool de HikariCP.
 *
 * <p>Si el bulkhead está lleno o el guardado falla: {@code log.warn} y la entrada sale por el logger {@code AUDIT}
 * con el mismo {@code auditEntryId}; no se reingiere. No es transaccional: si la instancia cae antes de guardarla,
 * se pierde.
 */
@Slf4j
@Component
public class OutboxFailedWriteAudit implements FailedWriteAudit, AutoCloseable {

    static final String BULKHEAD = "auditFailedWrite";
    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");
    private static final Duration TRANSACTION_TIMEOUT = Duration.ofSeconds(2);

    private final AuditMessageFactory auditMessageFactory;
    private final OutboxEventMapper outboxEventMapper;
    private final TransactionTemplate transactionTemplate;
    private final Bulkhead bulkhead;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public OutboxFailedWriteAudit(AuditMessageFactory auditMessageFactory, OutboxEventMapper outboxEventMapper,
            PlatformTransactionManager transactionManager, BulkheadRegistry bulkheadRegistry) {
        this.auditMessageFactory = auditMessageFactory;
        this.outboxEventMapper = outboxEventMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setTimeout(Math.toIntExact(TRANSACTION_TIMEOUT.toSeconds()));
        this.bulkhead = bulkheadRegistry.bulkhead(BULKHEAD);
    }

    @Override
    public void record(FailedWriteRequest request) {
        UUID auditEntryId = UuidV7.next();
        if (!bulkhead.tryAcquirePermission()) {
            fallback(request, auditEntryId, "bulkhead-full");
            return;
        }
        try {
            executor.execute(() -> save(request, auditEntryId));
        } catch (RejectedExecutionException rejected) {
            bulkhead.onComplete();
            fallback(request, auditEntryId, "executor-rejected");
        }
    }

    private void save(FailedWriteRequest request, UUID auditEntryId) {
        try {
            transactionTemplate.executeWithoutResult(
                    status -> outboxEventMapper.insert(auditMessageFactory.failedWrite(request, auditEntryId)));
        } catch (RuntimeException exception) {
            fallback(request, auditEntryId, exception.getClass().getSimpleName());
        } finally {
            bulkhead.onComplete();
        }
    }

    private static void fallback(FailedWriteRequest request, UUID auditEntryId, String reason) {
        AuditContext context = request.context();
        log.warn("Escritura fallida no guardada en el outbox; sale por el logger AUDIT: auditEntryId={}, reason={}",
                auditEntryId, reason);
        AUDIT.atWarn()
                .addKeyValue("auditEntryId", auditEntryId)
                .addKeyValue("entryType", "WRITE_REQUEST")
                .addKeyValue("operationId", context.operationId())
                .addKeyValue("httpMethod", context.httpMethod())
                .addKeyValue("requestPath", context.requestPath())
                .addKeyValue("actorType", context.actorType())
                .addKeyValue("actorId", context.actorId())
                .addKeyValue("clientId", context.clientId())
                .addKeyValue("sourceIp", context.sourceIp())
                .addKeyValue("status", request.httpStatus())
                .addKeyValue("outcome", request.outcome())
                .addKeyValue("durationMs", request.durationMs())
                .addKeyValue("problemType", request.problemType())
                .addKeyValue("correlationId", context.correlationId())
                .log("Escritura fallida (respaldo del outbox)");
    }

    /** Espera a que terminen los guardados en curso al apagar la instancia. */
    @Override
    public void close() {
        executor.close();
    }
}
