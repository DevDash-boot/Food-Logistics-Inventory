package com.foodlogistics.inventory.domain.product;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.product.dto.ProductRequest;
import com.foodlogistics.inventory.domain.product.dto.ProductResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final OrganizationRepository organizationRepository;

    private Organization findOrganizationById(Long organizationId) {
        return organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    public void addProduct(Long organizationId ,ProductRequest.AddProduct request) {

//        유일성 검사 필요. 문자에 공백 제거
        String sku = request.sku().trim();

//        받은 id로 조직이 있는지 검사
        Organization organization = findOrganizationById(organizationId);

//        조직 id와 sku간 복합 unique로 되어있어서 이부분 중복여부 검사
        if(productRepository.existsByOrganizationIdAndSku(organizationId, sku)) {
            throw new ApiException(ErrorCode.CONFLICT, "이미 등록된 상품코드입니다.");
        }

        Product product = request.toEntity(organization, sku);

        productRepository.save(product);
    }

    public PageResponse<ProductResponse.ListProducts> getProduct(
            Long organizationId, int page, ProductSort sortOption
    ) {

        findOrganizationById(organizationId);

        if (page < 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }

        Sort sort = switch (sortOption) {
            case ID -> Sort.by("id").descending();
            case SKU -> Sort.by("sku").ascending().and(Sort.by("id"));
            case NAME -> Sort.by("name").ascending().and(Sort.by("id"));
        };

        Pageable pageable = PageRequest.of(page, 20, sort);

        Page<ProductResponse.ListProducts> products = productRepository
                .findByOrganizationId(organizationId, pageable)
                .map(ProductResponse.ListProducts::from);

        return PageResponse.from(products);
    }

    public ProductResponse.ListProducts getProductDetail(Long id, Long organizationId) {
        Product product = productRepository.findByIdAndOrganizationId(id, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        return ProductResponse.ListProducts.from(product);
    }

    @Transactional
    public ProductResponse.UpdateProduct updateProduct(
            Long id, Long organizationId, ProductRequest.UpdateProduct updateProduct
    ) {
        Product product = productRepository.findByIdAndOrganizationId(id, organizationId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (updateProduct.name() != null) {
            String name = updateProduct.name().strip();

            if (name.isBlank()) {
                throw new ApiException(ErrorCode.INVALID_REQUEST, "상품명을 입력해주세요.");
            }

            product.changeName(name);
        }

        if (updateProduct.active() != null) {
            product.changeActive(updateProduct.active());
        }

        return new ProductResponse.UpdateProduct(
                product.getSku(),
                product.getName(),
                product.getStorageType(),
                product.isActive()
        );
    }
}
