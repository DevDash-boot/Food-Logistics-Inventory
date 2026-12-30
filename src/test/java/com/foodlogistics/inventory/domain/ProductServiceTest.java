package com.foodlogistics.inventory.domain;

import com.foodlogistics.inbound.inbound_order.InboundLineRepository;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.returnquality.qualityHold.QualityHoldRepository;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.category.ProductCategory;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import com.foodlogistics.inventory.domain.category.ProductCategoryRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.product.ProductService;
import com.foodlogistics.inventory.domain.product.dto.ProductRequest;
import com.foodlogistics.inventory.domain.product.dto.ProductResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProductServiceTest {
    private static final long ORGANIZATION_ID = 3L;

    private final ProductRepository productRepository = mock(ProductRepository.class);
    private final OrganizationRepository organizationRepository = mock(OrganizationRepository.class);
    private final ProductCategoryRepository categoryRepository = mock(ProductCategoryRepository.class);
    private final InventoryBalanceRepository balances = mock(InventoryBalanceRepository.class);
    private final ProductService productService =
            new ProductService(mock(com.foodlogistics.inventory.common.InventoryAuditor.class), productRepository, organizationRepository, categoryRepository, balances,
                    mock(InboundLineRepository.class), mock(QualityHoldRepository.class));

    @Test
    void 공백을_제거한_SKU를_조회와_저장에_사용한다() {
        Organization organization = mock(Organization.class);
        when(organizationRepository.findById(ORGANIZATION_ID)).thenReturn(Optional.of(organization));
        when(productRepository.save(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var request = new ProductRequest.AddProduct(" AB-1 ", "요거트", StorageType.CHILLED, null, null, null, null);

        productService.addProduct(ORGANIZATION_ID, request);

        verify(productRepository).existsByOrganizationIdAndSku(ORGANIZATION_ID, "AB-1");
        var savedProduct = ArgumentCaptor.forClass(Product.class);
        verify(productRepository).save(savedProduct.capture());
        assertEquals("AB-1", savedProduct.getValue().getSku());
        assertSame(organization, savedProduct.getValue().getOrganization());
        assertEquals(StorageType.CHILLED, savedProduct.getValue().getStorageType());
        assertEquals(ProductCategoryGroup.UNCATEGORIZED, savedProduct.getValue().getCategoryGroup());
        assertNull(savedProduct.getValue().getCategory());
        verifyNoInteractions(categoryRepository);
    }

    @Test
    void 같은_조직에_SKU가_이미_있으면_저장하지_않는다() {
        when(organizationRepository.findById(ORGANIZATION_ID))
                .thenReturn(Optional.of(mock(Organization.class)));
        when(productRepository.existsByOrganizationIdAndSku(ORGANIZATION_ID, "AB-1"))
                .thenReturn(true);
        var request = new ProductRequest.AddProduct(" AB-1 ", "요거트", StorageType.CHILLED, null, null, null, null);

        ApiException exception = assertThrows(ApiException.class,
                () -> productService.addProduct(ORGANIZATION_ID, request));

        assertEquals(ErrorCode.CONFLICT, exception.getErrorCode());
        verify(productRepository, never()).save(any(Product.class));
    }

    @Test
    void 조직이_없으면_상품_저장소를_호출하지_않는다() {
        when(organizationRepository.findById(ORGANIZATION_ID)).thenReturn(Optional.empty());
        var request = new ProductRequest.AddProduct("AB-1", "요거트", StorageType.CHILLED, null, null, null, null);

        ApiException exception = assertThrows(ApiException.class,
                () -> productService.addProduct(ORGANIZATION_ID, request));

        assertEquals(ErrorCode.NOT_FOUND, exception.getErrorCode());
        verifyNoInteractions(productRepository);
    }

    @Test
    void 대분류만_선택하면_상세_카테고리_없이_등록한다() {
        when(organizationRepository.findById(ORGANIZATION_ID))
                .thenReturn(Optional.of(mock(Organization.class)));
        when(productRepository.save(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var request = new ProductRequest.AddProduct(
                "AB-1", "요거트", StorageType.CHILLED, ProductCategoryGroup.DAIRY, null, null, null);

        var response = ProductResponse.AddProduct.from(productService.addProduct(ORGANIZATION_ID, request));

        assertEquals(ProductCategoryGroup.DAIRY, response.categoryGroup());
        assertNull(response.categoryId());
        assertNull(response.categoryName());
        verifyNoInteractions(categoryRepository);
    }

    @Test
    void 같은_조직의_상세_카테고리로_대분류를_결정한다() {
        when(organizationRepository.findById(ORGANIZATION_ID))
                .thenReturn(Optional.of(mock(Organization.class)));
        ProductCategory category = mock(ProductCategory.class);
        when(category.getId()).thenReturn(12L);
        when(category.getName()).thenReturn("요거트류");
        when(category.getCategoryGroup()).thenReturn(ProductCategoryGroup.DAIRY);
        when(categoryRepository.findByIdAndOrganizationId(12L, ORGANIZATION_ID))
                .thenReturn(Optional.of(category));
        when(productRepository.save(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var request = new ProductRequest.AddProduct("AB-1", "요거트", StorageType.CHILLED, null, 12L, null, null);

        Product product = productService.addProduct(ORGANIZATION_ID, request);
        var response = ProductResponse.AddProduct.from(product);

        assertSame(category, product.getCategory());
        assertEquals(ProductCategoryGroup.DAIRY, response.categoryGroup());
        assertEquals(12L, response.categoryId());
        assertEquals("요거트류", response.categoryName());
    }

    @Test
    void 현재_조직에서_상세_카테고리를_찾지_못하면_저장하지_않는다() {
        when(organizationRepository.findById(ORGANIZATION_ID))
                .thenReturn(Optional.of(mock(Organization.class)));
        when(categoryRepository.findByIdAndOrganizationId(12L, ORGANIZATION_ID))
                .thenReturn(Optional.empty());
        var request = new ProductRequest.AddProduct("AB-1", "요거트", StorageType.CHILLED, null, 12L, null, null);

        ApiException exception = assertThrows(ApiException.class,
                () -> productService.addProduct(ORGANIZATION_ID, request));

        assertEquals(ErrorCode.NOT_FOUND, exception.getErrorCode());
        verify(productRepository, never()).save(any(Product.class));
    }

    @Test
    void 대분류와_상세_카테고리가_일치하지_않으면_저장하지_않는다() {
        when(organizationRepository.findById(ORGANIZATION_ID))
                .thenReturn(Optional.of(mock(Organization.class)));
        ProductCategory category = mock(ProductCategory.class);
        when(category.getCategoryGroup()).thenReturn(ProductCategoryGroup.DAIRY);
        when(categoryRepository.findByIdAndOrganizationId(12L, ORGANIZATION_ID))
                .thenReturn(Optional.of(category));
        var request = new ProductRequest.AddProduct(
                "AB-1", "요거트", StorageType.CHILLED, ProductCategoryGroup.SEAFOOD, 12L, null, null);

        ApiException exception = assertThrows(ApiException.class,
                () -> productService.addProduct(ORGANIZATION_ID, request));

        assertEquals(ErrorCode.INVALID_REQUEST, exception.getErrorCode());
        verify(productRepository, never()).save(any(Product.class));
    }

    @Test
    void 사용_중지만_요청하면_상품명이_유지된다() {
        Product product = Product.builder().name("요거트").status(InventoryStatus.ACTIVE).build();
        when(productRepository.findForUpdateByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.of(product));

        var response = productService.updateProduct(
                42L, ORGANIZATION_ID, new ProductRequest.UpdateProduct(null, InventoryStatus.INACTIVE, null, null, null, null));

        assertEquals("요거트", product.getName());
        assertEquals(InventoryStatus.INACTIVE, product.getStatus());
        assertEquals("요거트", response.name());
        assertEquals(InventoryStatus.INACTIVE, response.status());
    }

    @Test
    void 상품명만_요청하면_공백을_제거하고_사용_상태를_유지한다() {
        ProductCategory category = ProductCategory.builder()
                .categoryGroup(ProductCategoryGroup.DAIRY).name("요거트류").build();
        Product product = Product.builder().name("요거트").status(InventoryStatus.ACTIVE)
                .categoryGroup(ProductCategoryGroup.DAIRY).category(category).build();
        when(productRepository.findForUpdateByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.of(product));

        var response = productService.updateProduct(
                42L, ORGANIZATION_ID, new ProductRequest.UpdateProduct(" 새 요거트 ", null, null, null, null, null));

        assertEquals("새 요거트", product.getName());
        assertEquals(InventoryStatus.ACTIVE, product.getStatus());
        assertEquals("새 요거트", response.name());
        assertEquals(InventoryStatus.ACTIVE, response.status());
        assertSame(category, product.getCategory());
        assertEquals(ProductCategoryGroup.DAIRY, response.categoryGroup());
        assertEquals("요거트류", response.categoryName());
        verifyNoInteractions(categoryRepository);
    }

    @Test
    void 현재_조직에서_상품을_찾지_못하면_수정할_수_없다() {
        when(productRepository.findForUpdateByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.empty());

        ApiException exception = assertThrows(ApiException.class,
                () -> productService.updateProduct(
                        42L, ORGANIZATION_ID, new ProductRequest.UpdateProduct(null, InventoryStatus.INACTIVE, null, null, null, null)));

        assertEquals(ErrorCode.NOT_FOUND, exception.getErrorCode());
    }

    @Test
    void 상세_카테고리만_지정하면_대분류도_함께_변경한다() {
        Product product = Product.builder().categoryGroup(ProductCategoryGroup.DAIRY).build();
        ProductCategory category = mock(ProductCategory.class);
        when(category.getCategoryGroup()).thenReturn(ProductCategoryGroup.SEAFOOD);
        when(category.getId()).thenReturn(12L);
        when(category.getName()).thenReturn("생선");
        when(productRepository.findForUpdateByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.of(product));
        when(categoryRepository.findByIdAndOrganizationId(12L, ORGANIZATION_ID))
                .thenReturn(Optional.of(category));

        var response = productService.updateProduct(
                42L, ORGANIZATION_ID, new ProductRequest.UpdateProduct(null, null, null, 12L, null, null));

        assertSame(category, product.getCategory());
        assertEquals(ProductCategoryGroup.SEAFOOD, response.categoryGroup());
        assertEquals(12L, response.categoryId());
        assertEquals("생선", response.categoryName());
    }

    @Test
    void 대분류만_수정하면_기존_상세_카테고리를_해제한다() {
        ProductCategory category = ProductCategory.builder()
                .categoryGroup(ProductCategoryGroup.DAIRY).name("요거트류").build();
        Product product = Product.builder()
                .categoryGroup(ProductCategoryGroup.DAIRY).category(category).build();
        when(productRepository.findForUpdateByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.of(product));

        var response = productService.updateProduct(42L, ORGANIZATION_ID,
                new ProductRequest.UpdateProduct(null, null, ProductCategoryGroup.DAIRY, null, null, null));

        assertNull(product.getCategory());
        assertEquals(ProductCategoryGroup.DAIRY, response.categoryGroup());
        assertNull(response.categoryId());
        assertNull(response.categoryName());
        verifyNoInteractions(categoryRepository);
    }

    @Test
    void deletesProductAndPreventsReactivation() {
        Product product = Product.builder().status(InventoryStatus.ACTIVE).build();
        when(productRepository.findForUpdateByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.of(product));
        when(productRepository.findByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.of(product));

        productService.deleteProduct(42L, ORGANIZATION_ID);

        assertEquals(InventoryStatus.DELETED, product.getStatus());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(ApiException.class,
                () -> productService.updateProduct(42L, ORGANIZATION_ID,
                        new ProductRequest.UpdateProduct(null, InventoryStatus.ACTIVE, null, null, null, null))).getErrorCode());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(ApiException.class,
                () -> productService.getProductDetail(42L, ORGANIZATION_ID)).getErrorCode());
        assertEquals(InventoryStatus.DELETED, product.getStatus());
    }

    @Test
    void rejectsDeletedStatusInProductPatchBeforeChangingName() {
        Product product = Product.builder().name("Original").status(InventoryStatus.ACTIVE).build();
        when(productRepository.findForUpdateByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.of(product));

        ApiException exception = assertThrows(ApiException.class, () -> productService.updateProduct(
                42L, ORGANIZATION_ID, new ProductRequest.UpdateProduct(
                        "Changed", InventoryStatus.DELETED, null, null, null, null)));

        assertEquals(ErrorCode.INVALID_REQUEST, exception.getErrorCode());
        assertEquals("Original", product.getName());
        assertEquals(InventoryStatus.ACTIVE, product.getStatus());
    }
}
