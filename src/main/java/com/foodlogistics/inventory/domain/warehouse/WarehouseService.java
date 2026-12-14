package com.foodlogistics.inventory.domain.warehouse;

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
    private final WarehouseRepository warehouseRepository;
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

        return warehouseRepository.save(addWarehouse.toEntity(organization, code));
    }

    public PageResponse<WarehouseResponse.ListItem> getWarehouses(Long organizationId, int page) {
        Pageable pageable = PageRequest.of(page, 20, Sort.by("code"));

        Page<WarehouseResponse.ListItem> warehouses = warehouseRepository
                .findAllByOrganizationId(organizationId, pageable)
                .map(WarehouseResponse.ListItem::from);

        return PageResponse.from(warehouses);
    }

    @Transactional
    public WarehouseResponse.ListItem updateWarehouse(
            Long id, Long organizationId, WarehouseRequest.UpdateWarehouse request
    ) {
        Warehouse warehouse = warehouseRepository.findByIdAndOrganizationId(id, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        warehouse.changeName(request.name().strip());
        return WarehouseResponse.ListItem.from(warehouse);
    }

}
