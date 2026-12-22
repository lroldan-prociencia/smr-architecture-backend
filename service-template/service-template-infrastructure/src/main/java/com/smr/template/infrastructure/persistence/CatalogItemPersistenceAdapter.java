package com.smr.template.infrastructure.persistence;

import com.smr.template.domain.exception.CatalogItemIdConflictException;
import com.smr.template.domain.exception.CatalogItemVersionConflictException;
import com.smr.template.domain.model.CatalogItem;
import com.smr.template.domain.model.CatalogItemCriteria;
import com.smr.template.domain.model.CatalogItemDetails;
import com.smr.template.domain.model.CatalogItemId;
import com.smr.template.domain.model.CatalogItemPage;
import com.smr.template.domain.model.CatalogItemStatus;
import com.smr.template.domain.port.AuditEntry;
import com.smr.template.domain.port.AuditTrail;
import com.smr.template.domain.port.CatalogItemRepository;
import com.smr.template.infrastructure.audit.RowChanges;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adaptador MyBatis del puerto {@link CatalogItemRepository} sobre la tabla heredada {@code lista}.
 *
 * <p>Bloqueo optimista con la columna {@code version}: si un {@code UPDATE} no afecta filas, otra
 * operación modificó el ítem (no hay borrado físico) y se lanza
 * {@link CatalogItemVersionConflictException}. Sin caché Redis hasta que Redis esté disponible.
 *
 * <p>Agregado auditado (ADR-026): después de que la escritura afectó una fila, y en la misma transacción, compara
 * las filas del estado anterior y el nuevo y registra solo los campos cambiados con {@link AuditTrail}. Un
 * conflicto de versión no llega a registrar nada.
 */
@Repository
@RequiredArgsConstructor
public class CatalogItemPersistenceAdapter implements CatalogItemRepository {

    private static final int ACTIVE_CODE = 1;
    private static final int INACTIVE_CODE = 0;
    static final String AGGREGATE_TYPE = "CatalogItem";
    /** El id y la versión viajan aparte en la entrada; no son campos cambiados. */
    private static final Set<String> NOT_AUDITED_FIELDS = Set.of("id", "version");

    private final CatalogItemMapper catalogItemMapper;
    private final AuditTrail auditTrail;

    @Override
    public CatalogItemId nextId() {
        return new CatalogItemId(Math.toIntExact(catalogItemMapper.nextId()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CatalogItem> findById(CatalogItemId id) {
        return Optional.ofNullable(catalogItemMapper.selectById(id.value())).map(CatalogItemPersistenceAdapter::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public CatalogItemPage search(CatalogItemCriteria criteria) {
        Integer statusCode = criteria.status() == null ? null : toCode(criteria.status());
        var items = catalogItemMapper
                .search(criteria.catalogType(), statusCode, criteria.size(), criteria.offset())
                .stream()
                .map(CatalogItemPersistenceAdapter::toDomain)
                .toList();
        return new CatalogItemPage(items, catalogItemMapper.count(criteria.catalogType(), statusCode));
    }

    @Override
    @Transactional
    public void insert(CatalogItem item) {
        CatalogItemRow row = toRow(item);
        try {
            catalogItemMapper.insert(row);
        } catch (DuplicateKeyException exception) {
            throw new CatalogItemIdConflictException(item.id());
        }
        audit(item, "CREATE", null, null, row);
    }

    @Override
    @Transactional
    public void update(CatalogItem previous, CatalogItem updated) {
        CatalogItemRow row = toRow(updated);
        if (catalogItemMapper.update(row) == 0) {
            throw new CatalogItemVersionConflictException(updated.id());
        }
        audit(updated, "UPDATE", previous.version(), toRow(previous), row);
    }

    @Override
    @Transactional
    public void updateStatus(CatalogItem previous, CatalogItem updated) {
        if (catalogItemMapper.updateStatus(updated.id().value(), toCode(updated.status()), updated.version()) == 0) {
            throw new CatalogItemVersionConflictException(updated.id());
        }
        audit(updated, "DEACTIVATE", previous.version(), toRow(previous), toRow(updated));
    }

    /**
     * Pendiente (ADR-030): la tabla heredada {@code lista} no tiene {@code public_id}, así que la plantilla envía su id
     * numérico. Sobre una tabla del DBA se envía el {@code public_id} (la columna {@code aggregate_public_id} es
     * {@code uuid}).
     */
    private void audit(CatalogItem item, String action, Long versionFrom, CatalogItemRow previousRow,
            CatalogItemRow updatedRow) {
        auditTrail.record(new AuditEntry(AGGREGATE_TYPE, String.valueOf(item.id().value()), versionFrom,
                item.version(), action, RowChanges.between(previousRow, updatedRow, NOT_AUDITED_FIELDS)));
    }

    private static CatalogItem toDomain(CatalogItemRow row) {
        CatalogItemId parentId = row.parentId() == null || row.parentId() <= 0 ? null : new CatalogItemId(row.parentId());
        CatalogItemDetails details = new CatalogItemDetails(row.catalogType(), row.code(), row.description(),
                row.siafCode(), row.sortOrder(), row.tag(), row.concytecCode(), parentId);
        return new CatalogItem(new CatalogItemId(row.id()), details, toStatus(row.statusCode()), row.version());
    }

    private static CatalogItemRow toRow(CatalogItem item) {
        CatalogItemDetails details = item.details();
        Integer parentId = details.parentId() == null ? null : details.parentId().value();
        return new CatalogItemRow(item.id().value(), details.catalogType(), details.code(), details.description(),
                toCode(item.status()), details.siafCode(), details.sortOrder(), details.tag(), details.concytecCode(),
                parentId, item.version());
    }

    private static int toCode(CatalogItemStatus status) {
        return switch (status) {
            case ACTIVE -> ACTIVE_CODE;
            case INACTIVE -> INACTIVE_CODE;
        };
    }

    private static CatalogItemStatus toStatus(int code) {
        return switch (code) {
            case ACTIVE_CODE -> CatalogItemStatus.ACTIVE;
            case INACTIVE_CODE -> CatalogItemStatus.INACTIVE;
            default -> throw new IllegalStateException("Código de estado de ítem de catálogo desconocido: " + code);
        };
    }
}
