package com.foodlogistics.inventory.domain.StorageLocation;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.StorageLocation.dto.StorageLocationRequest;
import com.foodlogistics.inventory.domain.StorageLocation.dto.StorageLocationResponse;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.inventory.domain.warehouse.WarehouseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StorageLocationService {
    private final StorageLocalRepository storageLocalRepository;
    private final WarehouseRepository warehouseRepository;

    private Warehouse findWarehouseAndOrganizationById(Long warehouseId, Long organizationId) {
        return warehouseRepository.findByIdAndOrganizationId(warehouseId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    @Transactional
    public StorageLocation addStorageLocation(
            Long organizationId,
            long warehouseId,
            StorageLocationRequest.AddStorageLocation addStorageLocation
    ) {
        Warehouse warehouse = findWarehouseAndOrganizationById(warehouseId, organizationId);

        String code = addStorageLocation.code().strip();

        if (storageLocalRepository.existsByWarehouseIdAndCode(warehouseId, code)) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 등록된 보관 위치 코드입니다.");
        }

        return storageLocalRepository.save(addStorageLocation.toEntity(code, warehouse));

    }

    public PageResponse<StorageLocationResponse.ListItem> getStorageLocation (
            Long organizationId, Long warehouseId, Pageable pageable
    ) {
        Warehouse warehouse = findWarehouseAndOrganizationById(warehouseId, organizationId);

        Page<StorageLocationResponse.ListItem> locations = storageLocalRepository.findByWarehouseId(warehouseId, pageable)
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
        findWarehouseAndOrganizationById(warehouseId, organizationId);

        StorageLocation location = storageLocalRepository.findByIdAndWarehouseId(locationid, warehouseId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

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

        return location;
    }


}
