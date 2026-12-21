package com.smr.template.api.adapter;

import com.smr.template.api.generated.model.CatalogItemCreateRequest;
import com.smr.template.api.generated.model.CatalogItemPage;
import com.smr.template.api.generated.model.CatalogItemResponse;
import com.smr.template.api.generated.model.CatalogItemStatus;
import com.smr.template.api.generated.model.CatalogItemUpdateRequest;
import com.smr.template.application.command.CreateCatalogItemCommand;
import com.smr.template.application.command.UpdateCatalogItemCommand;
import com.smr.template.domain.model.CatalogItem;
import com.smr.template.domain.model.CatalogItemDetails;

/** Traduce entre los DTOs generados desde OpenAPI y los comandos/modelos de la aplicación. */
final class CatalogItemApiMapper {

    private CatalogItemApiMapper() {
    }

    static CreateCatalogItemCommand toCommand(CatalogItemCreateRequest request) {
        return new CreateCatalogItemCommand(request.getCatalogType(), request.getCode(), request.getDescription(),
                request.getSiafCode(), request.getSortOrder(), request.getTag(), request.getConcytecCode(),
                request.getParentId());
    }

    static UpdateCatalogItemCommand toCommand(int catalogItemId, CatalogItemUpdateRequest request) {
        return new UpdateCatalogItemCommand(catalogItemId, request.getCatalogType(), request.getCode(),
                request.getDescription(), request.getSiafCode(), request.getSortOrder(), request.getTag(),
                request.getConcytecCode(), request.getParentId(), toDomain(request.getStatus()),
                request.getVersion());
    }

    static com.smr.template.domain.model.CatalogItemStatus toDomain(CatalogItemStatus status) {
        return status == null ? null : switch (status) {
            case ACTIVE -> com.smr.template.domain.model.CatalogItemStatus.ACTIVE;
            case INACTIVE -> com.smr.template.domain.model.CatalogItemStatus.INACTIVE;
        };
    }

    static CatalogItemResponse toResponse(CatalogItem item) {
        CatalogItemDetails details = item.details();
        return new CatalogItemResponse(item.id().value(), details.catalogType(), toApi(item.status()), item.version())
                .code(details.code())
                .description(details.description())
                .siafCode(details.siafCode())
                .sortOrder(details.sortOrder())
                .tag(details.tag())
                .concytecCode(details.concytecCode())
                .parentId(details.parentId() == null ? null : details.parentId().value());
    }

    static CatalogItemPage toResponse(com.smr.template.domain.model.CatalogItemPage page, int pageNumber, int size) {
        return new CatalogItemPage(
                page.items().stream().map(CatalogItemApiMapper::toResponse).toList(),
                pageNumber, size, page.totalElements());
    }

    private static CatalogItemStatus toApi(com.smr.template.domain.model.CatalogItemStatus status) {
        return switch (status) {
            case ACTIVE -> CatalogItemStatus.ACTIVE;
            case INACTIVE -> CatalogItemStatus.INACTIVE;
        };
    }
}
