package com.foodlogistics.returnquality.returnToSupplier;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.returnquality.qualityHold.QualityHold;
import com.foodlogistics.returnquality.qualityHold.QualityHoldRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReturnToSupplierService {
    private final ReturnToSupplierRepository returnToSupplierRepository;
    private final UserRepository userRepository;
    private final QualityHoldRepository qualityHoldRepository;
    private final ApplicationEventPublisher eventPublisher;

    /// 반송 처리.
    @Transactional
    public ReturnToSupplierRes.ReturnRes returnToSupplier(JwtPrincipal jwtPrincipal , ReturnToSupplierReq.ReturnReq req ,
                                                          Long orderId) {
        User processor = userRepository.findById(jwtPrincipal.userId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));

        QualityHold qualityHold = qualityHoldRepository.findWithLockIdAndOrderIdAndOrgId(
                req.qualityHoldId() , orderId , jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if(req.remainingQuantity() != qualityHold.getRemainingQuantity()) {
            throw new ApiException(ErrorCode.CONFLICT , "격리 수량이 변경되었습니다. 새로고침 후 다시 해주세요");
        }

        qualityHold.returnToSupplier(req.returnQuantity());

        ReturnToSupplier rts = ReturnToSupplier.builder()
                .qualityHold(qualityHold)
                .returnQuantity(req.returnQuantity())
                .reason(req.reason())
                .processor(processor)
                .build();

        returnToSupplierRepository.save(rts);
        eventPublisher.publishEvent(new AuditLogEvent(jwtPrincipal.organizationId() , processor.getId() ,
                "RETURNED_TO_SUPPLIER" , "QualityHold" , qualityHold.getId() ,
                "거래처 반송 수량 " + req.returnQuantity()));

        return new ReturnToSupplierRes.ReturnRes(
                rts.getId() , processor.getId() ,
                rts.getReturnQuantity() , qualityHold.getRemainingQuantity());
    }


    /// 반송 기록 조회.
    public PageResponse<ReturnToSupplierRes.ReturnListRes> returnList(JwtPrincipal jwtPrincipal , Pageable pageable) {
        if(pageable.getSort().isUnsorted()) {
            pageable = PageRequest.of(pageable.getPageNumber() , pageable.getPageSize() ,
                    Sort.by(Sort.Direction.DESC , "processedAt" , "id"));
        }

        Page<ReturnToSupplierRes.ReturnListRes> res = returnToSupplierRepository
                .findReturnList(jwtPrincipal.organizationId() , pageable);

        return PageResponse.from(res);
    }
}
