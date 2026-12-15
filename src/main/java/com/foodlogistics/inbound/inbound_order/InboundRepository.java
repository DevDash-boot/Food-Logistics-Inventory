package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.inventory.domain.product.Product;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;


public interface InboundRepository extends JpaRepository<InboundOrder , Long> {

    // TODO 추후 productRepository 생성된다면 제거후 productRepository에서 사용.
    @Query("""
        select p from Product p
        where p.id in (:productIds) and p.organization.id = :orgId
""")
   List<Product> findProductsByProductIds(@Param("productIds") List<Long> productIds ,
                                                    @Param("orgId") Long orgId);


    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InboundOrder> findWithLockByIdAndOrganizationId(Long id , Long organizationId);
}
