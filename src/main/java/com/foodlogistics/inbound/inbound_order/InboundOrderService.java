package com.foodlogistics.inbound.inbound_order;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InboundOrderService {

    /// 입고요청 등록.
    @Transactional
    public void orderCreate(InboundOrderReq.OrderReq orderReq){

    }

}
