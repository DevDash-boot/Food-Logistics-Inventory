package com.foodlogistics.inventory.domain.category;

import com.foodlogistics.inventory.common.InventoryAuditor;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.category.dto.ProductCategoryRequest;
import com.foodlogistics.inventory.domain.category.dto.ProductCategoryResponse;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductCategoryService {

    private final InventoryAuditor auditor;

    private final ProductRepository productRepository;
    private final ProductCategoryRepository productCategoryRepository;
    private final OrganizationRepository organizationRepository;

    @Transactional
    public ProductCategory addCategory(
            Long organizationId,
            ProductCategoryRequest.AddCategory addCategory
    ) {
        Organization organization =  organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        String name = addCategory.name().strip();

        if (productCategoryRepository.existsByOrganizationIdAndCategoryGroupAndName(
                organizationId, addCategory.categoryGroup(), name
        )) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 등록된 상세 카테고리 이름입니다.");
        }

        ProductCategory saved = productCategoryRepository.save(addCategory.toEntity(organization, name));
        auditor.record(organizationId, "PRODUCT_CATEGORY_CREATED", "ProductCategory", saved.getId(), name);
        return saved;
    }

    public List<ProductCategoryResponse.ListItem> getCategories(
            Long organizationId,
            ProductCategoryGroup categoryGroup
    ) {
        return productCategoryRepository
                .findAllByOrganizationIdAndCategoryGroupOrderByNameAsc(organizationId, categoryGroup)
                .stream()
                .map(ProductCategoryResponse.ListItem::from)
                .toList();
    }

    @Transactional
    public ProductCategory updateCategory(
            Long categoryId,
            Long organizationId,
            ProductCategoryRequest.UpdateCategory request
    ) {
        ProductCategory category = productCategoryRepository
                .findByIdAndOrganizationId(categoryId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        String name = request.name().strip();

        if (productCategoryRepository.existsByOrganizationIdAndCategoryGroupAndNameAndIdNot(
                organizationId, category.getCategoryGroup(), name, categoryId
        )) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 등록된 상세 카테고리 이름입니다.");
        }

        String previous = category.getName();
        category.changeName(name);
        auditor.record(organizationId, "PRODUCT_CATEGORY_UPDATED", "ProductCategory", category.getId(), previous + " -> " + name);
        return category;
    }

    @Transactional
    public void deleteCategory(Long categoryId, Long organizationId) {
        ProductCategory category = productCategoryRepository
                .findByIdAndOrganizationId(categoryId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (productRepository.existsByCategoryId(categoryId)) {
            throw new ApiException(ErrorCode.CONFLICT, "상품이 연결된 상세 카테고리는 삭제할 수 없습니다.");
        }

        productCategoryRepository.delete(category);
        auditor.record(organizationId, "PRODUCT_CATEGORY_DELETED", "ProductCategory", category.getId(), category.getName());
    }
}
