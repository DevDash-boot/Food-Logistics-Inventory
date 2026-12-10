package com.foodlogistics.inventory.domain;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.product.ProductService;
import com.foodlogistics.inventory.domain.product.dto.ProductRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ProductServiceTest {
    private static final long ORGANIZATION_ID = 3L;

    private final ProductRepository productRepository = mock(ProductRepository.class);
    private final OrganizationRepository organizationRepository = mock(OrganizationRepository.class);
    private final ProductService productService = new ProductService(productRepository, organizationRepository);

    @Test
    void 공백을_제거한_SKU를_조회와_저장에_사용한다() {
        Organization organization = mock(Organization.class);
        when(organizationRepository.findById(ORGANIZATION_ID)).thenReturn(Optional.of(organization));
        var request = new ProductRequest.AddProduct(" AB-1 ", "요거트", StorageType.CHILLED);

        productService.addProduct(ORGANIZATION_ID, request);

        verify(productRepository).existsByOrganizationIdAndSku(ORGANIZATION_ID, "AB-1");
        var savedProduct = ArgumentCaptor.forClass(Product.class);
        verify(productRepository).save(savedProduct.capture());
        assertEquals("AB-1", savedProduct.getValue().getSku());
        assertSame(organization, savedProduct.getValue().getOrganization());
    }

    @Test
    void 같은_조직에_SKU가_이미_있으면_저장하지_않는다() {
        when(organizationRepository.findById(ORGANIZATION_ID))
                .thenReturn(Optional.of(mock(Organization.class)));
        when(productRepository.existsByOrganizationIdAndSku(ORGANIZATION_ID, "AB-1"))
                .thenReturn(true);
        var request = new ProductRequest.AddProduct(" AB-1 ", "요거트", StorageType.CHILLED);

        ApiException exception = assertThrows(ApiException.class,
                () -> productService.addProduct(ORGANIZATION_ID, request));

        assertEquals(ErrorCode.CONFLICT, exception.getErrorCode());
        verify(productRepository, never()).save(any(Product.class));
    }

    @Test
    void 조직이_없으면_상품_저장소를_호출하지_않는다() {
        when(organizationRepository.findById(ORGANIZATION_ID)).thenReturn(Optional.empty());
        var request = new ProductRequest.AddProduct("AB-1", "요거트", StorageType.CHILLED);

        ApiException exception = assertThrows(ApiException.class,
                () -> productService.addProduct(ORGANIZATION_ID, request));

        assertEquals(ErrorCode.NOT_FOUND, exception.getErrorCode());
        verifyNoInteractions(productRepository);
    }

    @Test
    void 사용_중지만_요청하면_상품명이_유지된다() {
        Product product = Product.builder().name("요거트").active(true).build();
        when(productRepository.findByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.of(product));

        var response = productService.updateProduct(
                42L, ORGANIZATION_ID, new ProductRequest.UpdateProduct(null, false));

        assertEquals("요거트", product.getName());
        assertFalse(product.isActive());
        assertEquals("요거트", response.name());
        assertFalse(response.active());
    }

    @Test
    void 상품명만_요청하면_공백을_제거하고_사용_상태를_유지한다() {
        Product product = Product.builder().name("요거트").active(true).build();
        when(productRepository.findByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.of(product));

        var response = productService.updateProduct(
                42L, ORGANIZATION_ID, new ProductRequest.UpdateProduct(" 새 요거트 ", null));

        assertEquals("새 요거트", product.getName());
        assertTrue(product.isActive());
        assertEquals("새 요거트", response.name());
        assertTrue(response.active());
    }

    @Test
    void 현재_조직에서_상품을_찾지_못하면_수정할_수_없다() {
        when(productRepository.findByIdAndOrganizationId(42L, ORGANIZATION_ID))
                .thenReturn(Optional.empty());

        ApiException exception = assertThrows(ApiException.class,
                () -> productService.updateProduct(
                        42L, ORGANIZATION_ID, new ProductRequest.UpdateProduct(null, false)));

        assertEquals(ErrorCode.NOT_FOUND, exception.getErrorCode());
    }
}
