package com.foodlogistics.outbound.customer;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 출고처 엔터티의 수정과 사용 중지 규칙을 DB 없이 확인한다. (#8)
class CustomerTest {

    private static final Organization ORG = new Organization(1L, OrganizationStatus.ACTIVE, "테스트 조직");

    private Customer newCustomer() {
        return Customer.create(ORG, "C001", "기존 출고처", "서울");
    }

    private void assertApiError(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(expected);
    }

    @Test
    void 이름과_배송지를_수정하고_코드는_그대로다() {
        Customer customer = newCustomer();

        customer.update("새 출고처", "부산");

        assertThat(customer.getName()).isEqualTo("새 출고처");
        assertThat(customer.getAddress()).isEqualTo("부산");
        assertThat(customer.getCode()).isEqualTo("C001");
        assertThat(customer.isActive()).isTrue();
    }

    @Test
    void 배송지를_비워서_수정할_수_있다() {
        Customer customer = newCustomer();

        customer.update("기존 출고처", null);

        assertThat(customer.getAddress()).isNull();
    }

    @Test
    void 이름이_비어_있으면_VALIDATION_FAILED이고_값은_유지된다() {
        Customer customer = newCustomer();

        assertApiError(() -> customer.update(null, "부산"), ErrorCode.VALIDATION_FAILED);
        assertApiError(() -> customer.update("  ", "부산"), ErrorCode.VALIDATION_FAILED);
        assertThat(customer.getName()).isEqualTo("기존 출고처");
        assertThat(customer.getAddress()).isEqualTo("서울");
    }

    @Test
    void 사용_중지했다가_다시_사용할_수_있다() {
        Customer customer = newCustomer();

        customer.deactivate();
        assertThat(customer.isActive()).isFalse();

        customer.activate();
        assertThat(customer.isActive()).isTrue();
    }

    @Test
    void 이미_같은_상태면_INVALID_STATE() {
        Customer customer = newCustomer();

        assertApiError(customer::activate, ErrorCode.INVALID_STATE);
        customer.deactivate();
        assertApiError(customer::deactivate, ErrorCode.INVALID_STATE);
        assertThat(customer.isActive()).isFalse();
    }

    @Test
    void 사용_중지해도_이름과_배송지는_수정할_수_있다() {
        Customer customer = newCustomer();
        customer.deactivate();

        customer.update("새 출고처", "대구");

        assertThat(customer.getName()).isEqualTo("새 출고처");
        assertThat(customer.isActive()).isFalse();
    }
}
