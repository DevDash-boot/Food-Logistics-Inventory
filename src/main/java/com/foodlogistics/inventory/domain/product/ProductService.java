package com.foodlogistics.inventory.domain.product;

import com.foodlogistics.inventory.common.InventoryAuditor;
import com.foodlogistics.inbound.inbound_order.InboundLineRepository;
import com.foodlogistics.inbound.inbound_order.InboundStatus;
import com.foodlogistics.inventory.common.InventoryPagination;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.category.ProductCategory;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import com.foodlogistics.inventory.domain.category.ProductCategoryRepository;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.product.dto.ProductRequest;
import com.foodlogistics.inventory.domain.product.dto.ProductResponse;
import com.foodlogistics.returnquality.qualityHold.QualityHoldRepository;
import com.foodlogistics.returnquality.qualityHold.QualityHoldStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductService {

    private final InventoryAuditor auditor;

    private final ProductRepository productRepository;
    private final OrganizationRepository organizationRepository;
    private final ProductCategoryRepository productCategoryRepository;
    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final InboundLineRepository inboundLineRepository;
    private final QualityHoldRepository qualityHoldRepository;

    private Organization findOrganizationById(Long organizationId) {
        return organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    @Transactional
    public Product addProduct(Long organizationId ,ProductRequest.AddProduct addProduct) {

//        유일성 검사 필요. 문자에 공백 제거
        String sku = addProduct.sku().trim();

//        받은 id로 조직이 있는지 검사
        Organization organization = findOrganizationById(organizationId);

        ProductCategoryGroup resolvedGroup = addProduct.categoryGroup();
        ProductCategory resolvedCategory = null;

        if (addProduct.categoryId() != null) {
            resolvedCategory = productCategoryRepository
                    .findByIdAndOrganizationId(addProduct.categoryId(), organizationId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            if (resolvedGroup != null && resolvedGroup != resolvedCategory.getCategoryGroup()) {
                throw new ApiException(
                        ErrorCode.INVALID_REQUEST,
                        "상세 카테고리가 선택한 대분류에 속하지 않습니다."
                );
            }

            resolvedGroup = resolvedCategory.getCategoryGroup();

        }

        if (resolvedGroup == null) {
            resolvedGroup = ProductCategoryGroup.UNCATEGORIZED;
        }

//        조직 id와 sku간 복합 unique로 되어있어서 이부분 중복여부 검사
        if(productRepository.existsByOrganizationIdAndSku(organizationId, sku)) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 등록된 상품코드입니다.");
        }

        Product saved = productRepository.save(addProduct.toEntity(organization, sku, resolvedGroup, resolvedCategory));
        auditor.record(organizationId, "PRODUCT_CREATED", "Product", saved.getId(), sku);
        return saved;
    }

    public PageResponse<ProductResponse.ListProducts> getProduct(
            Long organizationId,
            int page,
            ProductSort sortOption,
            ProductCategoryGroup categoryGroup,
            Long categoryId
    ) {

        findOrganizationById(organizationId);

        if (page < 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }

        if (categoryId != null && categoryId <= 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }

        Sort sort = switch (sortOption) {
            case ID -> Sort.by("id").descending();
            case SKU -> Sort.by("sku").ascending().and(Sort.by("id"));
            case NAME -> Sort.by("name").ascending().and(Sort.by("id"));
        };

        Pageable pageable = PageRequest.of(page, InventoryPagination.PAGE_SIZE, sort);

        Page<ProductResponse.ListProducts> products = productRepository
                .findProducts(organizationId, InventoryStatus.DELETED, categoryGroup, categoryId, pageable)
                .map(ProductResponse.ListProducts::from);

        return PageResponse.from(products);
    }

    public ProductResponse.ListProducts getProductDetail(Long id, Long organizationId) {
        Product product = requireVisibleProduct(productRepository.findByIdAndOrganizationId(id, organizationId));
        return ProductResponse.ListProducts.from(product);
    }

    @Transactional
    public ProductResponse.UpdateProduct updateProduct(
            Long id, Long organizationId, ProductRequest.UpdateProduct updateProduct
    ) {
        Product product = requireVisibleProduct(productRepository.findForUpdateByIdAndOrganizationId(id, organizationId));

        if (updateProduct.status() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.INVALID_REQUEST, "삭제는 DELETE 요청으로 처리해 주세요.");
        }

        ProductCategoryGroup requestedGroup = updateProduct.categoryGroup();
        Long categoryId = updateProduct.categoryId();

        if (categoryId != null) {
            ProductCategory category = productCategoryRepository
                    .findByIdAndOrganizationId(categoryId, organizationId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            ProductCategoryGroup actualGroup = category.getCategoryGroup();
            if (requestedGroup != null && requestedGroup != actualGroup) {
                throw new ApiException(
                        ErrorCode.INVALID_REQUEST,
                        "상세 카테고리가 선택한 대분류에 속하지 않습니다."
                );
            }

            product.changeCategory(actualGroup, category);
        }else if (requestedGroup != null) {
            product.changeCategory(requestedGroup, null);
        }

        if (updateProduct.name() != null) {
            String name = updateProduct.name().strip();

            if (name.isBlank()) {
                throw new ApiException(ErrorCode.INVALID_REQUEST, "상품명을 입력해주세요.");
            }

            product.changeName(name);
        }

        if (updateProduct.status() != null) {
            product.changeStatus(updateProduct.status());
        }

        if (updateProduct.imminentDays() != null) {
            product.changeImminentDays(updateProduct.imminentDays());
        }

        if (updateProduct.minShippableDays() != null) {
            product.changeMinShippableDays(updateProduct.minShippableDays());
        }

        auditor.record(organizationId, "PRODUCT_UPDATED", "Product", product.getId(), "%s, %s, 임박 %d일, 출고 최소 %d일".formatted(
                product.getName(), product.getStatus(), product.getImminentDays(), product.getMinShippableDays()));
        return ProductResponse.UpdateProduct.from(product);
    }

    @Transactional
    public void deleteProduct(Long id, Long organizationId) {
        // 1. 상품 잠금 조회 및 조직 검증
        Product product = requireVisibleProduct(
                productRepository.findForUpdateByIdAndOrganizationId(
                        id,
                        organizationId
                )
        );

        List<InboundStatus> activeStatuses = List.of(
                InboundStatus.REQUESTED,
                InboundStatus.INSPECTING,
                InboundStatus.PASSED,
                InboundStatus.PARTIAL_PASSED,
                InboundStatus.PUTAWAY_PENDING
        );

        // 진행 중인 입고 존재 여부 검증.
        if (inboundLineRepository
                .existsByProduct_IdAndInboundOrder_Organization_IdAndInboundOrder_StatusIn(
                        id, organizationId, activeStatuses
                )) {
            throw new ApiException(ErrorCode.CONFLICT , "입고가 진행 중인 상품은 삭제할 수 없습니다.");
        }

        // 미처리 격리 재고 검증.
        if (qualityHoldRepository
                .existsByInventoryLot_Product_IdAndInventoryLot_Product_Organization_IdAndStatusAndRemainingQuantityGreaterThan(
                        id, organizationId, QualityHoldStatus.HELD, 0
                )) {
            throw new ApiException(ErrorCode.CONFLICT , "격리 재고가 남아 있는 상품은 삭제할 수 없습니다.");
        }


        // 2. 상품에 연결된 전체 LOT 잔여 재고 검증
        if (inventoryBalanceRepository
                .findStockIdByProductIdForUpdate(id)
                .isPresent()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "재고가 남아 있는 상품은 삭제할 수 없습니다."
            );
        }

        // 3. 상품 논리 삭제
        product.changeStatus(InventoryStatus.DELETED);
        auditor.record(organizationId, "PRODUCT_DELETED", "Product", product.getId(), product.getSku());
    }

    private Product requireVisibleProduct(Optional<Product> result) {
        Product product = result.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (product.getStatus() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        return product;
    }
}
