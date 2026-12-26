package com.foodlogistics.inventory.domain.product;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

//    organizationId, sku 복합 Unique. 두 변수 조합이 중복되는지 검사한다.
    boolean existsByOrganizationIdAndSku(Long organizationId, String sku);

    @EntityGraph(attributePaths = {"category"})
    @Query("""
        SELECT p
        FROM Product p
        WHERE p.organization.id = :organizationId
        AND p.status <> :status
        AND (:categoryGroup IS NULL OR p.categoryGroup = :categoryGroup)
        AND (:categoryId IS NULL OR p.category.id = :categoryId)
        """)
    Page<Product> findProducts(
            @Param("organizationId") Long organizationId,
            @Param("status") InventoryStatus status,
            @Param("categoryGroup") ProductCategoryGroup categoryGroup,
            @Param("categoryId") Long categoryId,
            Pageable pageable
    );

    Optional<Product> findByIdAndOrganizationId(Long id, Long organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Product> findForUpdateByIdAndOrganizationId(Long id, Long organizationId);

    boolean existsByCategoryId(Long categoryId);

    // 적치 시 삭제되지 않은 상품 잠금 조회
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Product> findForUpdateByIdAndOrganizationIdAndStatusNot(
            Long id,
            Long organizationId,
            InventoryStatus status
    );
}
