package com.foodlogistics.inventory.domain.category;

import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductCategoryServiceTest {
    private static final long CATEGORY_ID = 12L;
    private static final long ORGANIZATION_ID = 3L;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ProductCategoryRepository productCategoryRepository;

    @Mock
    private OrganizationRepository organizationRepository;

    @Mock
    private com.foodlogistics.inventory.common.InventoryAuditor auditor;

    @InjectMocks
    private ProductCategoryService productCategoryService;

    @Test
    void deletesCategoryWhenNoProductReferencesIt() {
        ProductCategory category = category();
        when(productCategoryRepository.findByIdAndOrganizationId(CATEGORY_ID, ORGANIZATION_ID))
                .thenReturn(Optional.of(category));
        when(productRepository.existsByCategoryId(CATEGORY_ID)).thenReturn(false);

        productCategoryService.deleteCategory(CATEGORY_ID, ORGANIZATION_ID);

        verify(productRepository).existsByCategoryId(CATEGORY_ID);
        verify(productCategoryRepository).delete(category);
        verify(auditor).record(ORGANIZATION_ID, "PRODUCT_CATEGORY_DELETED", "ProductCategory", category.getId(), category.getName());
    }

    @Test
    void rejectsDeletionWhenProductReferencesCategory() {
        when(productCategoryRepository.findByIdAndOrganizationId(CATEGORY_ID, ORGANIZATION_ID))
                .thenReturn(Optional.of(category()));
        when(productRepository.existsByCategoryId(CATEGORY_ID)).thenReturn(true);

        ApiException exception = assertThrows(ApiException.class,
                () -> productCategoryService.deleteCategory(CATEGORY_ID, ORGANIZATION_ID));

        assertEquals(ErrorCode.CONFLICT, exception.getErrorCode());
        verify(productCategoryRepository, never()).delete(any(ProductCategory.class));
    }

    @Test
    void rejectsDeletionWhenCategoryIsNotFoundInOrganization() {
        when(productCategoryRepository.findByIdAndOrganizationId(CATEGORY_ID, ORGANIZATION_ID))
                .thenReturn(Optional.empty());

        ApiException exception = assertThrows(ApiException.class,
                () -> productCategoryService.deleteCategory(CATEGORY_ID, ORGANIZATION_ID));

        assertEquals(ErrorCode.NOT_FOUND, exception.getErrorCode());
        verifyNoInteractions(productRepository);
        verify(productCategoryRepository, never()).delete(any(ProductCategory.class));
    }

    private ProductCategory category() {
        return ProductCategory.builder()
                .categoryGroup(ProductCategoryGroup.DAIRY)
                .name("요거트류")
                .build();
    }
}
