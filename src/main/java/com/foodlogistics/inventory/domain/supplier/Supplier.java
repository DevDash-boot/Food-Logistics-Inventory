package com.foodlogistics.inventory.domain.supplier;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.InventoryStatus;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Builder
@Entity
@Getter
@Table(
        name = "supplier",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_supplier_organization_code",
                columnNames = {"organization_id", "code"}
        )
)
@AllArgsConstructor
@NoArgsConstructor
public class Supplier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id; //	거래처의 DB 식별자

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Column(nullable = false, length = 255)
    private String code; // 조직 안에서 거래처를 구분하는 업무 코드

    @Column(nullable = false, length = 255)
    private String name; //	화면에 표시할 거래처명

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InventoryStatus status = InventoryStatus.ACTIVE; // 거래처의 상태

    public void changeName(String name) {
        this.name = name;
    }

    public void changeStatus(InventoryStatus status) {
        this.status = status;
    }

}
