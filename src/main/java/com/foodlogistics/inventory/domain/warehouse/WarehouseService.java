package com.foodlogistics.inventory.domain.warehouse;

import com.foodlogistics.inventory.common.InventoryAuditor;
import com.foodlogistics.inventory.common.InventoryPagination;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.warehouse.dto.WarehouseRequest;
import com.foodlogistics.inventory.domain.warehouse.dto.WarehouseResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WarehouseService {

    private final InventoryAuditor auditor;
    private final WarehouseRepository warehouseRepository;
    private final StorageLocalRepository storageLocalRepository;
    private final OrganizationRepository organizationRepository;

    private Organization findOrganizationById(Long organizationId) {
        return organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    @Transactional
    public Warehouse addWarehouse(Long organizationId, WarehouseRequest.AddWarehouse addWarehouse) {
        String code = addWarehouse.code().strip();

        Organization organization = findOrganizationById(organizationId);

        if (warehouseRepository.existsByOrganizationIdAndCode(organizationId, code)) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 등록된 창고 코드입니다.");
        }

        Warehouse saved = warehouseRepository.save(addWarehouse.toEntity(organization, code));
        auditor.record(organizationId, "WAREHOUSE_CREATED", "Warehouse", saved.getId(), code);
        return saved;
    }

    public PageResponse<WarehouseResponse.ListItem> getWarehouses(
            Long organizationId,
            int page
    ) {
        return getWarehouses(organizationId, page, InventoryPagination.PAGE_SIZE);
    }

    public PageResponse<WarehouseResponse.ListItem> getWarehouses(
            Long organizationId,
            int page,
            int size
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("code"));

        Page<WarehouseResponse.ListItem> warehouses = warehouseRepository
                .findAllByOrganizationIdAndStatusNot(organizationId, InventoryStatus.DELETED, pageable)
                .map(WarehouseResponse.ListItem::from);

        return PageResponse.from(warehouses);
    }

    @Transactional
    public WarehouseResponse.ListItem updateWarehouse(
            Long id, Long organizationId, WarehouseRequest.UpdateWarehouse request
    ) {
        Warehouse warehouse = findVisibleWarehouseForUpdate(id, organizationId);

        if (request.status() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.INVALID_REQUEST, "삭제는 DELETE 요청으로 처리해 주세요.");
        }

        if (request.name() != null) {
            String name = request.name().strip();
            if (name.isBlank()) {
                throw new ApiException(ErrorCode.INVALID_REQUEST, "창고명을 입력해 주세요.");
            }
            warehouse.changeName(name);
        }

        if (request.status() != null) {
            warehouse.changeStatus(request.status());
        }

        auditor.record(organizationId, "WAREHOUSE_UPDATED", "Warehouse", warehouse.getId(), warehouse.getName() + ", " + warehouse.getStatus());
        return WarehouseResponse.ListItem.from(warehouse);
    }

    @Transactional
    public void deleteWarehouse(Long id, Long organizationId) {
        Warehouse warehouse = findVisibleWarehouseForUpdate(id, organizationId);
        if (storageLocalRepository.existsByWarehouseIdAndStatusNot(id, InventoryStatus.DELETED)) {
            throw new ApiException(ErrorCode.CONFLICT, "보관 위치가 남아 있는 창고는 삭제할 수 없습니다.");
        }

        warehouse.changeStatus(InventoryStatus.DELETED);
        auditor.record(organizationId, "WAREHOUSE_DELETED", "Warehouse", warehouse.getId(), warehouse.getName());
    }

    private Warehouse findVisibleWarehouseForUpdate(Long id, Long organizationId) {
        Warehouse warehouse = warehouseRepository.findForUpdateByIdAndOrganizationId(id, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (warehouse.getStatus() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        return warehouse;
    }
}
