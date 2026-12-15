package com.foodlogistics.inventory.domain.category;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductCategoryRepository extends JpaRepository<ProductCategory, Long> {

    Optional<ProductCategory> findByIdAndOrganizationId(Long id, Long organizationId);

    boolean existsByOrganizationIdAndCategoryGroupAndName(Long organizationId, ProductCategoryGroup categoryGroup, String name);

    List<ProductCategory> findAllByOrganizationIdAndCategoryGroupOrderByNameAsc(Long organizationId, ProductCategoryGroup categoryGroup);

    boolean existsByOrganizationIdAndCategoryGroupAndNameAndIdNot(Long organizationId, ProductCategoryGroup categoryGroup, String name, Long id);

}