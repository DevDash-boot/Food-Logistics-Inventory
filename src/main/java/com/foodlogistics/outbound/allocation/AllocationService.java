package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.outboundOrder.OutboundLine;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/*
 * 출고 요청 할당 실행, 할당 조회, 할당 해제를 트랜잭션 단위로 묶는다. (이슈 #6, C 담당)
 * 재고 계산은 FefoAllocator에 맡기고, 여기서는 순서와 잠금, 저장을 책임진다.
 *
 * 규칙
 * - 만료 LOT와 격리 LOT는 할당하지 않고, 가용 수량보다 많이 할당하지 않는다.
 * - 같은 재고를 여러 출고 요청에 중복 할당하지 않는다. (출고 요청 잠금 + 재고 후보 잠금)
 * - 재고가 부족하면 가능한 만큼 부분 할당하고 WAITING_STOCK으로 둔다. 부족분은 해제 후 재할당한다.
 * - 같은 요청의 allocate를 다시 호출해도 수량이 두 번 잡히지 않는다. (멱등성)
 * - 중간에 예외가 나면 재고 수량과 Allocation이 모두 롤백된다.
 *
 * 이 이슈에서 하지 않는 것
 * - 피킹 작업 생성과 PICKED 전이(#9), 출고 확정·재고 차감과 확정 시점 재검사(#10), 권한 검사(#13)
 *
 * 테스트 포인트 (자동 테스트, 수동 확인만으로 끝내지 않는다)
 * - [정상] 두 LOT(50개·20개) FEFO 분할, 할당 후 가용·할당 수량 합계가 재고와 일치
 * - [실패] 가용 재고보다 큰 요청은 가용 수량까지만 할당하고 WAITING_STOCK
 * - [경계] 만료·격리·잔여 일수 미달 LOT 제외, 잔여 일수가 기준과 같으면 포함하고 하루 모자라면 제외
 * - [동시성] 같은 재고에 동시 출고 2건(각 7개, 재고 10개)을 보내도 중복·초과 할당이 없다
 * - [멱등성] allocate를 두 번 호출해도 수량이 두 번 잡히지 않는다
 * - [실패] 중간 예외 시 수량과 Allocation이 원복된다
 * - 동시성 테스트는 H2와 MySQL의 잠금 동작이 다를 수 있어 가능하면 Testcontainers(MySQL)로 돌린다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AllocationService {
    private final AllocationRepository allocationRepository;
    private final OutboundOrderRepository outboundOrderRepository;
    private final AllocationStockPort allocationStockPort;
    private final Clock outboundClock;
    private final FefoAllocator fefoAllocator = new FefoAllocator();

    // 할당 실행: 유통기한이 빠른 LOT부터 할당한다. (FEFO)
    @Transactional
    public AllocationRes.ResultDto allocate(Long organizationId, Long userId, Long outboundOrderId) {
        // 1. 출고 요청을 조직 범위에서 잠그고 조회
        OutboundOrder outboundOrder = outboundOrderRepository.findForUpdate(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        // 2. 이미 ALLOCATED 할당이 있으면 기존 결과 반환 (멱등성)
        List<Allocation> existing = allocationRepository.findByOutboundOrderIdAndAllocationStatus(outboundOrderId, AllocationStatus.ALLOCATED);
        if (!existing.isEmpty()) {
            return new AllocationRes.ResultDto(outboundOrder, existing);
        }
        // 3. 할당할 수 있는 상태인지 확인
        if (!outboundOrder.getStatus().isModifiable()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "할당할 수 없는 상태의 출고 요청입니다.");
        }
        // 4. 라인을 productId 오름차순으로 처리 (데드락 방지)
        LocalDate baseDate = outboundOrder.getRequestedDate().toLocalDate();    // 만료 판정일 = 출고 요청일
        List<OutboundLine> lines = outboundOrder.getLines().stream()
                .sorted(Comparator.comparing(OutboundLine::getProductId)).toList();
        List<Allocation> allocations = new ArrayList<>();
        boolean fullyAllocated = true;
        for (OutboundLine line : lines) {
            // 4-1. 후보 재고를 잠금과 함께 조회
            AllocationStockPort.StockCandidates stockCandidates = allocationStockPort
                    .getCandidatesForUpdate(organizationId, line.getProductId());
            // 4-2. FEFO 계산: LOT별 배정 수량(picks)과 부족 수량(shortage)
            FefoAllocator.Result result = fefoAllocator.allocate(line.getRequestedQuantity(),
                    stockCandidates.candidates(), baseDate, stockCandidates.minShippableDays());
            // 4-3. 재고 반영 + Allocation 생성
            for (FefoAllocator.Pick pick : result.picks()) {
                allocationStockPort.allocate(organizationId, userId, pick.inventoryBalanceId(), pick.quantity());
                allocations.add(Allocation.create(outboundOrder, line, pick.inventoryBalanceId(), pick.inventoryLotId(), pick.quantity()));
            }
            if (result.shortage() > 0) {
                fullyAllocated = false;
            }
        }
        // 5. 저장하고 출고 요청 상태 변경 (전부 할당 ALLOCATED, 부족 WAITING_STOCK)
        List<Allocation> saved = allocationRepository.saveAll(allocations);
        outboundOrder.applyAllocationResult(fullyAllocated);
        return new AllocationRes.ResultDto(outboundOrder, saved);
    }

    // 할당 해제: 할당한 수량을 가용 재고로 되돌리고 출고 요청을 REQUESTED로 바꾼다.
    @Transactional
    public AllocationRes.ResultDto release(Long organizationId, Long userId, Long outboundOrderId) {
        // 1. 출고 요청을 조직 범위에서 잠그고 조회
        OutboundOrder outboundOrder = outboundOrderRepository.findForUpdate(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        // 2. ALLOCATED 할당을 잠그고 조회
        List<Allocation> existing = allocationRepository.findForUpdateByOutboundOrderIdAndAllocationStatus(outboundOrderId, AllocationStatus.ALLOCATED);
        if (existing.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "해제할 할당이 없습니다");
        }
        // 3. inventoryBalanceId 오름차순으로 재고를 되돌리고 RELEASED로 변경 (데드락 방지)
        List<Allocation> allocations = existing.stream().sorted(Comparator.comparing(Allocation::getInventoryBalanceId)).toList();
        for (Allocation allocation : allocations) {
            allocationStockPort.release(organizationId, userId, allocation.getInventoryBalanceId(), allocation.getQuantity());
            allocation.release();
        }
        // 4. 출고 요청 상태를 REQUESTED로 되돌림
        outboundOrder.releaseAllocation();
        return new AllocationRes.ResultDto(outboundOrder, allocations);
    }

    // 할당 결과 조회: 없거나 다른 조직의 요청이면 404, 할당이 없으면 빈 목록
    public List<AllocationRes.AllocationDto> getAllocations(Long organizationId, Long outboundOrderId) {
        outboundOrderRepository.findDetail(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        return allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(outboundOrderId, organizationId)
                .stream().map(AllocationRes.AllocationDto::new).toList();
    }
}
