package com.foodlogistics.subscription.billing;

import com.foodlogistics.common.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentService {

    private final PaymentRepository paymentRepository;

    public PageResponse<PaymentRes> searchByOrganization(Long organizationId, Pageable pageable) {
        return PageResponse.from(
                paymentRepository.findAllBySubscription_Organization_IdOrderByIdDesc(
                                organizationId,
                                pageable
                        )
                        .map(PaymentRes::new)
        );
    }
}
