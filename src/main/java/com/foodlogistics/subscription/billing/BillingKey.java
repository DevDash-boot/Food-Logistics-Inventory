package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.organization.Organization;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "billing_key_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingKey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Column(name = "portone_billing_key", nullable = false, unique = true)
    private String portoneBillingKey;

    @Column(name = "method_label", nullable = false, length = 100)
    private String methodLabel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BillingKeyStatus status;

    private BillingKey(Organization organization, String portoneBillingKey, String methodLabel) {
        this.organization = organization;
        this.portoneBillingKey = portoneBillingKey;
        this.methodLabel = methodLabel;
        this.status = BillingKeyStatus.ACTIVE;
    }

    public static BillingKey create(Organization organization, String portoneBillingKey, String methodLabel) {
        if (organization == null) {
            throw new IllegalArgumentException("조직 정보는 필수입니다");
        }
        if (portoneBillingKey == null || portoneBillingKey.isBlank()) {
            throw new IllegalArgumentException("포트원 빌링키는 필수입니다");
        }
        if (methodLabel == null || methodLabel.isBlank()) {
            throw new IllegalArgumentException("결제수단 표시는 필수입니다");
        }
        return new BillingKey(organization, portoneBillingKey, methodLabel);
    }
}
