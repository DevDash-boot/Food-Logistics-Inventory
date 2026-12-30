package com.foodlogistics.inventory.domain.supplier;

import com.foodlogistics.inventory.common.InventoryAuditor;
import com.foodlogistics.inventory.common.InventoryPagination;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.supplier.dto.SupplierRequest;
import com.foodlogistics.inventory.domain.supplier.dto.SupplierResponse;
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
public class SupplierService {

    private final InventoryAuditor auditor;

    private final SupplierRepository supplierRepository;
    private final OrganizationRepository organizationRepository;

    private Organization findOrganizationById(Long organizationId) {
        return organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    @Transactional
    public Supplier addSupplier(Long organizationId, SupplierRequest.AddSupplier addSupplier) {
        String code = addSupplier.code().strip();

        Organization organization = findOrganizationById(organizationId);

        if (supplierRepository.existsByOrganizationIdAndCode(organizationId, code)) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 등록된 거래처 코드입니다.");
        }

        Supplier saved = supplierRepository.save(addSupplier.toEntity(organization, code));
        auditor.record(organizationId, "SUPPLIER_CREATED", "Supplier", saved.getId(), code);
        return saved;
    }

    public PageResponse<SupplierResponse.ListSuppliers> getSuppliers(
            Long organizationId, int page, SupplierSort sortOption
    ) {
        findOrganizationById(organizationId);

        if (page < 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }

        Sort sort = switch (sortOption) {
            case ID -> Sort.by("id").descending();
            case CODE -> Sort.by("code").ascending().and(Sort.by("id"));
            case NAME -> Sort.by("name").ascending().and(Sort.by("id"));
        };

        Pageable pageable = PageRequest.of(page, InventoryPagination.PAGE_SIZE, sort);

        Page<SupplierResponse.ListSuppliers> suppliers = supplierRepository
                .findByOrganizationIdAndStatusNot(organizationId, InventoryStatus.DELETED, pageable)
                .map(SupplierResponse.ListSuppliers::from);

        return PageResponse.from(suppliers);
    }

    @Transactional
    public Supplier supplierUpdate(
            Long organizationId, Long supplierId, SupplierRequest.UpdateSupplier updateSupplier
    ) {
        Supplier supplier = supplierRepository.findForUpdateByIdAndOrganizationId(supplierId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (supplier.getStatus() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

        if (updateSupplier.status() == InventoryStatus.DELETED) {
            throw new ApiException(
                    ErrorCode.INVALID_REQUEST,
                    "거래처 삭제는 삭제 API에서 처리해 주세요."
            );
        }

        if(updateSupplier.name() != null) {
            String name = updateSupplier.name().strip();

            if (name.isBlank()) {
                throw new ApiException(ErrorCode.INVALID_REQUEST, "거래처명을 입력해주세요.");
            }
            supplier.changeName(name);
        }

        if (updateSupplier.status() != null) {
            supplier.changeStatus(updateSupplier.status());
        }

        auditor.record(organizationId, "SUPPLIER_UPDATED", "Supplier", supplier.getId(), supplier.getName() + ", " + supplier.getStatus());
        return supplier;
    }

    @Transactional
    public void deleteSupplier(Long organizationId, Long supplierId) {
        Supplier supplier = supplierRepository
                .findForUpdateByIdAndOrganizationId(supplierId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (supplier.getStatus() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

        supplier.changeStatus(InventoryStatus.DELETED);
        auditor.record(organizationId, "SUPPLIER_DELETED", "Supplier", supplier.getId(), supplier.getName());
    }

}
