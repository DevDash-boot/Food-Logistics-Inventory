package com.foodlogistics.outbound.shippingInspection;

import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ShippingInspectionService {
    private final ShippingInspectionRepository shippingInspectionRepository;
    private final OutboundOrderRepository outboundOrderRepository;
    private final PickingService pickingService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock outboundClock;

    // 출고 검수
    // 묶음 잠금 뒤 최신 작업 목록을 읽기 위한 격리 수준
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShippingInspectionRes.InspectionDto inspect(Long organizationId, Long userId, Long outboundOrderId,
                                                       ShippingInspectionReq.CreateDto req) {
        OutboundOrder outboundOrder = outboundOrderRepository.findForUpdate(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        if (outboundOrder.getStatus() != OutboundStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "검수 중인 출고 요청이 아닙니다.");
        }
        boolean alreadyPassed = shippingInspectionRepository
                .findTopByOutboundOrderIdOrderByIdDesc(outboundOrderId)
                .map(latest -> latest.getResult() == ShippingInspectionResult.PASSED)
                .orElse(false);
        // 확정 전 불합격 정정 허용
        if (alreadyPassed && req.result() == ShippingInspectionResult.PASSED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "이미 검수에 합격한 출고 요청입니다.");
        }
        boolean hold = Boolean.TRUE.equals(req.hold());
        if (hold && req.result() == ShippingInspectionResult.PASSED) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "보류는 불합격일 때만 선택할 수 있습니다.");
        }
        // 검수 결과 저장 (재검수 이력은 건수만큼 쌓인다)
        ShippingInspection inspection = shippingInspectionRepository.save(
                ShippingInspection.create(outboundOrder, req.result(), req.reason(), LocalDateTime.now(outboundClock)));
        // 불합격이면 피킹 작업과 출고 요청을 재피킹 또는 보류 상태로 되돌린다
        if (req.result() == ShippingInspectionResult.FAILED) {
            pickingService.reopen(outboundOrder, hold);
        }
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_INSPECTED",
                "OutboundOrder",
                outboundOrder.getId(),
                "출고 검수 " + req.result() + (hold ? "(보류)" : "") + ", 출고 요청 상태: " + outboundOrder.getStatus()
        ));
        return new ShippingInspectionRes.InspectionDto(inspection);
    }

    // 할당을 해제하면 이전 합격은 무효다. 불합격 이력을 남겨 재할당한 상품을 다시 검수하게 한다
    @Transactional
    public void invalidatePassed(OutboundOrder outboundOrder, String reason) {
        shippingInspectionRepository.findTopByOutboundOrderIdOrderByIdDesc(outboundOrder.getId())
                .filter(latest -> latest.getResult() == ShippingInspectionResult.PASSED)
                .ifPresent(latest -> shippingInspectionRepository.save(ShippingInspection.create(
                        outboundOrder, ShippingInspectionResult.FAILED, reason,
                        LocalDateTime.now(outboundClock))));
    }

    // 검수 불합격 사유별 통계
    public List<ShippingInspectionRes.FailReasonDto> failReasons(Long organizationId, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 시작일은 종료일보다 늦을 수 없습니다.");
        }
        LocalDateTime fromTime = from == null ? null : from.atStartOfDay();
        LocalDateTime toExclusive = to == null ? null : to.plusDays(1).atStartOfDay();
        return shippingInspectionRepository.findFailReasonRows(organizationId, fromTime, toExclusive).stream()
                .map(ShippingInspectionRes.FailReasonDto::new)
                .toList();
    }
}
