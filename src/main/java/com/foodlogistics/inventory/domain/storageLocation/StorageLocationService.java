package com.foodlogistics.inventory.domain.storageLocation;

import com.foodlogistics.inventory.common.InventoryAuditor;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.storageLocation.dto.StorageLocationRequest;
import com.foodlogistics.inventory.domain.storageLocation.dto.StorageLocationResponse;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.inventory.domain.warehouse.WarehouseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StorageLocationService {

    private final InventoryAuditor auditor;
    private final StorageLocalRepository storageLocalRepository;
    private final WarehouseRepository warehouseRepository;
    private final InventoryBalanceRepository inventoryBalanceRepository;

    private Warehouse requireVisibleWarehouse(Optional<Warehouse> result) {
        Warehouse warehouse = result.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (warehouse.getStatus() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        return warehouse;
    }

    @Transactional
    public StorageLocation addStorageLocation(
            Long organizationId,
            long warehouseId,
            StorageLocationRequest.AddStorageLocation addStorageLocation
    ) {
        Warehouse warehouse = requireVisibleWarehouse(warehouseRepository.findForUpdateByIdAndOrganizationId(warehouseId, organizationId));

        String code = addStorageLocation.code().strip();

        if (storageLocalRepository.existsByWarehouseIdAndCode(warehouseId, code)) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 등록된 보관 위치 코드입니다.");
        }

        StorageLocation saved = storageLocalRepository.save(addStorageLocation.toEntity(code, warehouse));
        auditor.record(organizationId, "STORAGE_LOCATION_CREATED", "StorageLocation", saved.getId(), code);
        return saved;

    }

    public PageResponse<StorageLocationResponse.ListItem> getStorageLocation (
            Long organizationId, Long warehouseId, Pageable pageable
    ) {
        Warehouse warehouse = requireVisibleWarehouse(warehouseRepository.findByIdAndOrganizationId(warehouseId, organizationId));

        Page<StorageLocationResponse.ListItem> locations = storageLocalRepository.findByWarehouseIdAndStatusNot(warehouseId, InventoryStatus.DELETED, pageable)
                .map(location -> StorageLocationResponse.ListItem.from(location, warehouse.getId()));

        return PageResponse.from(locations);
    }

    @Transactional
    public StorageLocation updateStorageLocation(
            Long organizationId,
            Long warehouseId,
            Long locationid,
            StorageLocationRequest.UpdateStorageLocation updateStorageLocation
    ) {
        requireVisibleWarehouse(warehouseRepository.findForUpdateByIdAndOrganizationId(warehouseId, organizationId));

        StorageLocation location = findVisibleLocationForUpdate(locationid, warehouseId);

        if (updateStorageLocation.code() != null) {
            String code = updateStorageLocation.code().strip();

            if (code.isBlank()) {
                throw new ApiException(
                        ErrorCode.INVALID_REQUEST, "보관 위치 코드를 입력해주세요."
                );
            }

            if (!code.equals(location.getCode())) {
                if (storageLocalRepository.existsByWarehouseIdAndCode(warehouseId, code)) {
                    throw new ApiException(
                            ErrorCode.CONFLICT, "이미 등록된 보관 위치 코드입니다."
                    );
                }

                location.changeCode(code);
            }
        }

        if (updateStorageLocation.active() != null) {
            location.changeActive(updateStorageLocation.active());
        }

        auditor.record(organizationId, "STORAGE_LOCATION_UPDATED", "StorageLocation", location.getId(), location.getCode() + ", " + location.getStatus());
        return location;
    }

    @Transactional
    public void deleteStorageLocation(Long organizationId, Long warehouseId, Long locationId) {
        // 1. 창고 잠금 조회 및 조직 검증
        requireVisibleWarehouse(
                warehouseRepository.findForUpdateByIdAndOrganizationId(
                        warehouseId,
                        organizationId
                )
        );

        // 2. 보관 위치 잠금 조회 및 삭제 상태 검증
        StorageLocation location =
                findVisibleLocationForUpdate(locationId, warehouseId);

        // 3. 보관 위치에 남아 있는 전체 재고 검증
        if (inventoryBalanceRepository
                .findStockIdByLocationIdForUpdate(locationId)
                .isPresent()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "재고가 남아 있는 보관 위치는 삭제할 수 없습니다."
            );
        }
        // 4. 보관 위치 논리 삭제
        location.changeStatus(InventoryStatus.DELETED);
        auditor.record(organizationId, "STORAGE_LOCATION_DELETED", "StorageLocation", location.getId(), location.getCode());
    }

    private StorageLocation findVisibleLocationForUpdate(Long locationId, Long warehouseId) {
        StorageLocation location = storageLocalRepository.findForUpdateByIdAndWarehouseId(locationId, warehouseId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (location.getStatus() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        return location;
    }

    // 조직별 보관 위치 목록 조회 및 조건별 검색
    public PageResponse<StorageLocationResponse.SearchItem> searchStorageLocations(
            Long organizationId,
            Long warehouseId,
            StorageType storageType,
            InventoryStatus status,
            Pageable pageable
    ) {
        // 1. 삭제 상태 직접 조회 방지
        if (status == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        // 2. 조직별 보관 위치 검색 및 DTO 변환
        Page<StorageLocationResponse.SearchItem> locations =
                storageLocalRepository.searchStorageLocations(
                        organizationId,
                        warehouseId,
                        storageType,
                        status,
                        InventoryStatus.DELETED,
                        pageable
                ).map(StorageLocationResponse.SearchItem::from);

        // 3. 공통 페이지 응답 반환
        return PageResponse.from(locations);
    }
}
