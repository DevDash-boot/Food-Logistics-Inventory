package com.foodlogistics.inventory.domain.warehouse;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.account.organization.Organization;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@Table(
        name = "warehouse",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_warehouse_organization_code",
                columnNames = {"organization_id", "code"}
        )
)
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Warehouse {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id; //	창고의 DB 식별자

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Column(nullable = false, length = 255)
    private String code; // 조직 내 창고 코드

    @Column(nullable = false, length = 255)
    private String name; //	화면에 표시할 창고명

    void changeName(String name) {
        this.name = name;
    }

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InventoryStatus status = InventoryStatus.ACTIVE;

    public void changeStatus(InventoryStatus status) {
        this.status = status;
    }
}
