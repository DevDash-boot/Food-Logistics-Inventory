package com.foodlogistics.returnquality.qualityHold;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inbound.inbound_order.InboundOrder;
import com.foodlogistics.inbound.inbound_order.ReceivingInspection;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QualityHoldService {
    private final QualityHoldRepository qualityHoldRepository;

    /// 불합격 격리 기록. (불합격 처리되면 자동격리)
    @Transactional
    public void holdFromInbound(ReceivingInspection inspection){
        InboundOrder order = inspection.getInboundLine().getInboundOrder();
        InventoryLot lot = inspection.getInventoryLot();

        if(inspection.getFailQuantity() <= 0) throw new ApiException(ErrorCode.VALIDATION_FAILED , "불합격 상품이 없습니다");
        if(lot == null) throw new ApiException(ErrorCode.INVALID_STATE , "LOT가 생성되지 않은 상품입니다");
        if(qualityHoldRepository.existsByInboundOrder_IdAndInventoryLot_Id(order.getId() , lot.getId())) {
            throw new ApiException(ErrorCode.DUPLICATE_REQUEST , "이미 격리중인 상품입니다");
        }

        qualityHoldRepository.save(QualityHold.fromInbound(inspection));
    }

    /// 격리 재고 조회.
    public PageResponse<QualityHoldRes.HoldListRes> holdList(JwtPrincipal jwtPrincipal , Pageable pageable) {
        if(pageable.getSort().isUnsorted()) {
            // 기본 정렬
            pageable = PageRequest.of(pageable.getPageNumber() , pageable.getPageSize() ,
                    Sort.by(Sort.Direction.DESC ,"createdAt" , "id"));
        }
        Page<QualityHoldRes.HoldListRes> res = qualityHoldRepository.findHoldList(jwtPrincipal.organizationId() ,
                QualityHoldSourceType.INBOUND , QualityHoldStatus.HELD , pageable);

        return PageResponse.from(res);
    }

}
