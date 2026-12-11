package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.inventory.domain.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InboundOrderService {
    private final InboundRepository inboundRepository;


    // TODO 동일 입고를 중복등록 방지 구현예정.
    /// 입고요청 등록.
    @Transactional
    public void orderCreate(JwtPrincipal jwtPrincipal , InboundOrderReq.OrderReq orderReq){
        Supplier supplier; // TODO 1. orgId , supplierId로 supplier 가져오기.

        // TODO 2. 이 업체와 거래 상태?


        // productId들만 추출.
        List<Long> productIds = orderReq.inboundLines().stream()
                .map(InboundOrderReq.LineReq::productId).toList();

        // 이 ids로 상품들 조회.


        // 요청받은 상품들(productid)과 이 id로 조회한 상품들 개수 확인.


        // 상품들을 map으로 변환.


        // inboundOrder 생성 후 저장.


        // inboundLine생성(map에서 바로 product 꺼내면됨) --> 리스트로 된다.


        // Line 저장.
    }

}




