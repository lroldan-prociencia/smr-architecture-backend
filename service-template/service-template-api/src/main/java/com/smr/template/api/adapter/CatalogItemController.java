package com.smr.template.api.adapter;

import com.smr.template.api.generated.CatalogItemsApi;
import com.smr.template.api.generated.model.CatalogItemCreateRequest;
import com.smr.template.api.generated.model.CatalogItemPage;
import com.smr.template.api.generated.model.CatalogItemResponse;
import com.smr.template.api.generated.model.CatalogItemStatus;
import com.smr.template.api.generated.model.CatalogItemUpdateRequest;
import com.smr.template.application.command.DeactivateCatalogItemCommand;
import com.smr.template.application.query.GetCatalogItemQuery;
import com.smr.template.application.query.ListCatalogItemsQuery;
import com.smr.template.application.service.CatalogItemService;
import com.smr.template.domain.model.CatalogItem;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Adaptador REST de {@code /v1/catalog-items}. Los usuarios entran con el rol {@code smr-catalog-manager} (token de
 * M01, ADR-029) y las aplicaciones con el scope {@code smr-service-template/catalog-items:read} para leer o
 * {@code smr-service-template/catalog-items:write} para escribir (token de Cognito, ADR-015). Como la operación la
 * usan ambos, las dos condiciones se combinan con {@code or} (api-openapi.md §5).
 */
@RestController
@RequiredArgsConstructor
public class CatalogItemController implements CatalogItemsApi {

    private static final String CAN_READ = "hasRole('smr-catalog-manager')"
            + " or hasAuthority('SCOPE_smr-service-template/catalog-items:read')";
    private static final String CAN_WRITE = "hasRole('smr-catalog-manager')"
            + " or hasAuthority('SCOPE_smr-service-template/catalog-items:write')";

    private final CatalogItemService catalogItemService;

    @Override
    @PreAuthorize(CAN_READ)
    public ResponseEntity<CatalogItemPage> listCatalogItems(@Nullable String catalogType,
            @Nullable CatalogItemStatus status, Integer page, Integer size) {
        var result = catalogItemService.listCatalogItems(
                new ListCatalogItemsQuery(catalogType, CatalogItemApiMapper.toDomain(status), page, size));
        return ResponseEntity.ok(CatalogItemApiMapper.toResponse(result, page, size));
    }

    @Override
    @PreAuthorize(CAN_READ)
    public ResponseEntity<CatalogItemResponse> getCatalogItem(Integer catalogItemId) {
        CatalogItem item = catalogItemService.getCatalogItem(new GetCatalogItemQuery(catalogItemId));
        return ResponseEntity.ok(CatalogItemApiMapper.toResponse(item));
    }

    @Override
    @PreAuthorize(CAN_WRITE)
    public ResponseEntity<CatalogItemResponse> createCatalogItem(CatalogItemCreateRequest request) {
        CatalogItem item = catalogItemService.createCatalogItem(CatalogItemApiMapper.toCommand(request));
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{catalogItemId}")
                .buildAndExpand(item.id().value())
                .toUri();
        return ResponseEntity.created(location).body(CatalogItemApiMapper.toResponse(item));
    }

    @Override
    @PreAuthorize(CAN_WRITE)
    public ResponseEntity<CatalogItemResponse> updateCatalogItem(Integer catalogItemId,
            CatalogItemUpdateRequest request) {
        CatalogItem item = catalogItemService.updateCatalogItem(CatalogItemApiMapper.toCommand(catalogItemId, request));
        return ResponseEntity.ok(CatalogItemApiMapper.toResponse(item));
    }

    @Override
    @PreAuthorize(CAN_WRITE)
    public ResponseEntity<Void> deactivateCatalogItem(Integer catalogItemId) {
        catalogItemService.deactivateCatalogItem(new DeactivateCatalogItemCommand(catalogItemId));
        return ResponseEntity.noContent().build();
    }
}
