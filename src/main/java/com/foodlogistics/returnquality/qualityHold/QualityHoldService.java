package com.foodlogistics.returnquality.qualityHold;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inbound.inbound_order.InboundOrder;
import com.foodlogistics.inbound.inbound_order.ReceivingInspection;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import lombok.RequiredArgsConstructor;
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
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "이미 격리중인 상품입니다");
        }

        qualityHoldRepository.save(QualityHold.fromInbound(inspection));
    }
}
