package com.foodlogistics.inventory.domain.supplier;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.supplier.dto.SupplierRequest;
import com.foodlogistics.inventory.domain.supplier.dto.SupplierResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SupplierService {

    private final SupplierRepository supplierRepository;
    private final OrganizationRepository organizationRepository;

    private Organization findOrganizationById(Long organizationId) {
        return organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    public Supplier addSupplier(Long organizationId, SupplierRequest.AddSupplier addSupplier) {
        String code = addSupplier.code();

        Organization organization = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (supplierRepository.existsByOrganizationIdAndCode(organizationId, code)) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 등록된 거래처 코드입니다.");
        }

        return supplierRepository.save(addSupplier.toEntity(organization, code));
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

        Pageable pageable = PageRequest.of(page, 20, sort);

        Page<SupplierResponse.ListSuppliers> suppliers = supplierRepository
                .findByOrganizationId(organizationId, pageable)
                .map(SupplierResponse.ListSuppliers::from);

        return PageResponse.from(suppliers);
    }

}
