package com.foodlogistics.inventory.domain;

import com.foodlogistics.account.organization.Organization;
import jakarta.persistence.*;
import lombok.Getter;

@Entity
@Getter
@Table(
        name = "supplier",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_supplier_organization_code",
                columnNames = {"organization_id", "code"}
        )
)
public class Supplier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id; //	거래처의 DB 식별자

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Column(nullable = false)
    private String code; // 조직 안에서 거래처를 구분하는 업무 코드

    @Column(nullable = false)
    private String name; //	화면에 표시할 거래처명

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SupplierStatus status; // 거래처의 상태

}
