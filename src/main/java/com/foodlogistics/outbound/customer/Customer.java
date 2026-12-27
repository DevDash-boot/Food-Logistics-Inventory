package com.foodlogistics.outbound.customer;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 출고처: 출고 요청이 나가는 곳. LOT별 출고처 추적(#8)의 기준이 된다.
@Entity
@Getter
@Table(
        name = "customer_tb",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_customer_organization_code",
                columnNames = {"organization_id", "code"}
        )
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Column(nullable = false, length = 50)
    private String code;    // 출고처 코드(조직 안에서 유일)

    @Column(nullable = false, length = 100)
    private String name;    // 출고처 이름

    @Column(length = 255)
    private String address; // 배송지

    @Column(nullable = false)
    private boolean active; // 신규 출고 요청에 쓸 수 있는지

    // 출고처 생성
    public static Customer create(Organization organization, String code, String name, String address) {
        if (organization == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조직은 필수입니다.");
        }
        if (code == null || code.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "출고처 코드는 필수입니다.");
        }
        if (name == null || name.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "출고처 이름은 필수입니다.");
        }
        Customer customer = new Customer();
        customer.organization = organization;
        customer.code = code;
        customer.name = name;
        customer.address = address;
        customer.active = true;
        return customer;
    }

    // 출고처 이름·배송지 수정
    public void update(String name, String address) {
        if (name == null || name.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "출고처 이름은 필수입니다.");
        }
        this.name = name;
        this.address = address;
    }

    // 신규 출고 요청에 쓸 수 없게 중지
    public void deactivate() {
        if (!active) {
            throw new ApiException(ErrorCode.INVALID_STATE, "이미 사용 중지된 출고처입니다.");
        }
        this.active = false;
    }

    // 다시 사용
    public void activate() {
        if (active) {
            throw new ApiException(ErrorCode.INVALID_STATE, "이미 사용 중인 출고처입니다.");
        }
        this.active = true;
    }
}
