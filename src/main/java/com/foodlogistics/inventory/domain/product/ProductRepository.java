package com.foodlogistics.inventory.domain.product;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

//    organizationId, sku 복합 Unique. 두 변수 조합이 중복되는지 검사한다.
    boolean existsByOrganizationIdAndSku(Long organizationId, String sku);

    Page<Product> findByOrganizationId(Long organizationId, Pageable pageable);

    Optional<Product> findByIdAndOrganizationId(Long id, Long organizationId);

    boolean existsByCategoryId(Long categoryId);
}
