package com.foodlogistics.inventory.domain.stocktake;

import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.inventory.common.InventoryPagination;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryAdjustment.InventoryAdjustmentRepository;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.stocktake.dto.StocktakeRequest;
import com.foodlogistics.inventory.domain.stocktake.dto.StocktakeResponse;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.inventory.domain.warehouse.WarehouseRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StocktakeService {

    private final StocktakeRepository stocktakeRepository;
    private final StocktakeLineRepository stocktakeLineRepository;
    private final WarehouseRepository warehouseRepository;
    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final EntityManager entityManager;
    private final InventoryAdjustmentRepository inventoryAdjustmentRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Transactional
    public Stocktake addStocktake(
            Long organizationId,
            StocktakeRequest.AddStocktake addStocktake
    ) {

//        1. 로그인한 조직의 실사 대상 창고 조회
        Warehouse warehouse = warehouseRepository
                .findByIdAndOrganizationId(addStocktake.warehouseId(), organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

//        2. 삭제된 창고 및 비활성 창고 검증
        if (warehouse.getStatus() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

        if (warehouse.getStatus() != InventoryStatus.ACTIVE) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

//        3. 동일한 재고가 심사 대상에 중복 등록됨 방지
        List<Long> inventoryBalanceIds = addStocktake.inventoryBalanceIds();

        if (new HashSet<>(inventoryBalanceIds).size() != inventoryBalanceIds.size()) {
            throw new ApiException(ErrorCode.INVALID_REQUEST, "중복된 재고가 포함되어 있습니다.");
        }

//    4. 로그인 조직 및 해당 창고에 소속된 재고 일괄 조회
        List<InventoryBalance> balances =
                inventoryBalanceRepository.findAllForStocktake(
                        inventoryBalanceIds,
                        organizationId,
                        warehouse.getId()
                );

//        5. 존재하지 않거나 다른 조직 또는 창고의 재고가 포함된 경우 차단
        if (balances.size() != inventoryBalanceIds.size()) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

//        6. 실사 작업 생성 및 저장
        Stocktake stocktake = stocktakeRepository.save(addStocktake.toEntity(warehouse, LocalDateTime.now(clock)));

//        7. 조회한 재고별로 실사 상세 생성
        List<StocktakeLine> stocktakeLines = balances.stream()
                .map(balance -> StocktakeLine.builder()
                        .stocktake(stocktake)
                        .inventoryBalance(balance)
                        .build()
                ).toList();

//        8. 심사 상세 일괄 저장
        stocktakeLineRepository.saveAll(stocktakeLines);

        return stocktake;
    }

//    로그인한 조직의 실사 목록을 최신 등록 순으로 조회함
    public PageResponse<StocktakeResponse.ListItem> getStocktakes(
            Long organizationId,
            int page
    ) {
        return getStocktakes(organizationId, page, InventoryPagination.PAGE_SIZE);
    }

    public PageResponse<StocktakeResponse.ListItem> getStocktakes(
            Long organizationId,
            int page,
            int size
    ) {
//        공통 페이지 크기를 적용하고 ID 내림차순으로 정렬
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").descending());

//        조직별 실사목록 조회 및 Response DTO 변환
        Page<StocktakeResponse.ListItem> stocktakes = stocktakeRepository
                .findAllByOrganizationId(organizationId, pageable)
                .map(StocktakeResponse.ListItem::from);

        return PageResponse.from(stocktakes);
    }

    // 실사 기본 정보 및 개별 재고 조사 결과 조회
    public StocktakeResponse.Detail getStocktakeDetail(
            Long organizationId, Long stocktakeId
    ) {
//        1. 로그인한 조직의 실사 작업 조회
        Stocktake stocktake = stocktakeRepository
                .findByIdAndOrganizationId(stocktakeId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

//        2. 해당 실사에 포함된 재고별 조사 결과 조회
        List<StocktakeLine> stocktakeLines = stocktakeLineRepository.findAllByStocktakeIdAndOrganizationId(stocktakeId, organizationId);

        return StocktakeResponse.Detail.from(stocktake, stocktakeLines);
    }

    @Transactional
    public StocktakeResponse.Detail completeStocktake(
            Long organizationId,
            Long stocktakeId,
            StocktakeRequest.CompleteStocktake request
    ) {
        // 1. 동일 실사 작업의 동시 완료를 방지하기 위해 비관적 락 획득
        Stocktake stocktake = stocktakeRepository
                .findForUpdateByIdAndOrganizationId(stocktakeId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 2. 실사 진행 중인 경우에만 완료 가능
        if (stocktake.getStatus() != StocktakeStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        // 3. 실사 상세 ID와 실측 수량을 Map으로 변환하고 중복 검사
        Map<Long, Integer> countedQuantities = new HashMap<>();

        for (StocktakeRequest.CountLine line : request.lines()) {
            if (countedQuantities.putIfAbsent(
                    line.stocktakeLineId(),
                    line.countedQuantity()
            ) != null) {
                throw new ApiException(
                        ErrorCode.INVALID_REQUEST,
                        "중복된 실사 상세가 포함되어 있습니다."
                );
            }
        }

        // 4. 해당 실사의 전체 조사 대상 조회
        List<StocktakeLine> stocktakeLines = stocktakeLineRepository
                .findAllByStocktakeIdAndOrganizationId(
                        stocktakeId,
                        organizationId
                );

        // 5. 실사 대상 누락 및 초과 입력 방지
        if (stocktakeLines.isEmpty()
                || stocktakeLines.size() != countedQuantities.size()) {
            throw new ApiException(
                    ErrorCode.INVALID_REQUEST,
                    "모든 실사 대상의 수량을 입력해 주세요."
            );
        }

//        여러 재고를 잠글 때, 재고 ID 순서로 잠금을 획득하여
//        서로 다른 실사 작업 간 데드락 발생 가능성을 줄임
        List<StocktakeLine> orderedLines = stocktakeLines.stream()
                .sorted(Comparator.comparing(
                        line -> line.getInventoryBalance().getId()
                ))
                .toList();


        for (StocktakeLine line : orderedLines) {

            // 다른 실사 상세 ID가 포함된 경우 차단
            Integer countedQuantity = countedQuantities.get(line.getId());

            if (countedQuantity == null) {
                throw new ApiException(
                        ErrorCode.INVALID_REQUEST,
                        "실사 대상이 일치하지 않습니다."
                );
            }

            // 6. 최신 재고 정보를 다시 조회하고 비관적 락 획득
            // 실사 완료 처리 중 외부 재고 변경을 방지한다.
            entityManager.refresh(
                    line.getInventoryBalance(),
                    LockModeType.PESSIMISTIC_WRITE
            );

//            실사 시작 당시의 재고 버전과 최신 재고 버전 비교
            line.validateBalanceVersion();

            // 7. 실측 수량 입력
            line.recordCount(countedQuantity);
        }

        // 8. 실사 완료 상태 및 완료 일시 기록
        stocktake.complete(LocalDateTime.now(clock));

        // 9. 실사 결과 및 차이 수량 반환
        return StocktakeResponse.Detail.from(stocktake, stocktakeLines);
    }

    // 실사 작업 취소
    @Transactional
    public StocktakeResponse.ListItem cancelStocktake(
            Long organizationId,
            Long userId,
            Long stocktakeId
    ) {
        // 1. 실사 잠금 조회 및 조직 검증
        Stocktake lockedStocktake = stocktakeRepository
                .findForUpdateByIdAndOrganizationId(
                        stocktakeId,
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 2. 선로딩된 실사 객체 분리
        entityManager.detach(lockedStocktake);

        // 3. 최신 실사 상태 잠금 재조회
        Stocktake stocktake = stocktakeRepository
                .findForUpdateByIdAndOrganizationId(
                        stocktakeId,
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 4. 기존 재고 조정 이력 검증
        if (inventoryAdjustmentRepository
                .findFirstByStocktakeLineStocktakeId(stocktakeId)
                .isPresent()) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "이미 재고 조정이 진행된 실사는 취소할 수 없습니다."
            );
        }

        // 5. 실사 취소 및 상태 검증
        stocktake.cancel();

        // 6. 실사 취소 감사 로그 기록
        eventPublisher.publishEvent(
                new AuditLogEvent(
                        organizationId,
                        userId,
                        "STOCKTAKE_CANCELLED",
                        "STOCKTAKE",
                        stocktake.getId(),
                        "실사 작업 취소 / 실사 ID: " + stocktake.getId()
                )
        );

        // 7. 취소 결과 반환
        return StocktakeResponse.ListItem.from(stocktake);
    }

    // 일부만 조정한 실사의 마감
    @Transactional
    public StocktakeResponse.ListItem closeStocktake(
            Long organizationId,
            Long userId,
            Long stocktakeId
    ) {
        Stocktake stocktake = stocktakeRepository
                .findForUpdateByIdAndOrganizationId(stocktakeId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        // 잠금 전에 읽은 상태 배제
        entityManager.refresh(stocktake);

        if (inventoryAdjustmentRepository.findFirstByStocktakeLineStocktakeId(stocktakeId).isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "조정 이력이 없는 실사는 취소해 주세요.");
        }

        stocktake.close();
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId, userId, "STOCKTAKE_CLOSED", "STOCKTAKE", stocktake.getId(),
                "실사 마감 / 실사 ID: " + stocktake.getId()));

        return StocktakeResponse.ListItem.from(stocktake);
    }

}
