package com.foodlogistics.inventory.domain.inventoryAdjustment;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryAdjustment.dto.InventoryAdjustmentRequest;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.stocktake.*;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryAdjustmentService {

    private final InventoryAdjustmentRepository inventoryAdjustmentRepository;
    private final StocktakeRepository stocktakeRepository;
    private final StocktakeLineRepository stocktakeLineRepository;
    private final StorageLocalRepository storageLocalRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher eventPublisher;
    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final ProductRepository productRepository;

    // 가용재고 및 보관 위치 사용량 변경
    private void changeInventoryQuantity(
            InventoryBalance balance,
            StorageLocation location,
            int quantityDelta
    ) {

        // DB에서 위치 사용량 검사와 증감을 동시에 처리한다.
        int updated = storageLocalRepository.updateUsedCapacity(
                location.getId(),
                location.getWarehouse().getId(),
                quantityDelta,
                InventoryStatus.ACTIVE
        );

        // 최대 용량 초과 또는 사용량 부족 등 갱신 실패 시 롤백
        if (updated != 1) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "보관 위치 사용량을 변경할 수 없습니다."
            );
        }

        // 직접 UPDATE한 DB 값과 영속성 컨텍스트의 값을 동기화한다.
        entityManager.refresh(location, LockModeType.PESSIMISTIC_WRITE);

        // 실제 가용재고 변경
        if (quantityDelta > 0) {
            balance.increaseAvailable(quantityDelta);
        } else {
            balance.decreaseAvailable(Math.negateExact(quantityDelta));
        }
    }

    @Transactional
    public InventoryAdjustment addAdjustment(
            Long organizationId,
            Long userId,
            InventoryAdjustmentRequest.AddAdjustment request
    ) {
        // 1. 실사 작업 잠금 및 조직 검증
        Stocktake lockedStocktake = stocktakeRepository
                .findForUpdateByIdAndOrganizationId(
                        request.stocktakeId(),
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

// 기존 영속성 컨텍스트에 남아 있는 실사 객체 분리
        entityManager.detach(lockedStocktake);

// 잠금을 유지한 상태에서 최신 실사 정보 재조회
        Stocktake stocktake = stocktakeRepository
                .findForUpdateByIdAndOrganizationId(
                        request.stocktakeId(),
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

//        2. 동일 승인 요청의 중복 처리 방지
        if (inventoryAdjustmentRepository.existsByRequestId(request.requestId().toString())) {
            throw new ApiException(ErrorCode.DUPLICATE_REQUEST);
        }

//        3. 실사가 완료된 경우에만 조정 가능
        if (stocktake.getStatus() != StocktakeStatus.COMPLETED) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

//        4. 승인자 조회 및 조직검증
        User approver = userRepository.findById(userId)
                .filter(user -> user.getOrganization() != null
                        && organizationId.equals(
                        user.getOrganization().getId()
                ))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 5. 실사 상세 전체 잠금 조회
        List<StocktakeLine> lockedLines = stocktakeLineRepository
                .findAllForUpdateByStocktakeIdAndStocktakeOrganizationIdOrderByIdAsc(
                        stocktake.getId(),
                        organizationId
                );

// 기존 영속성 컨텍스트에 남아 있는 실사 상세 객체 분리
        for (StocktakeLine lockedLine : lockedLines) {
            entityManager.detach(lockedLine);
        }

// 최신 누적 조정량과 기대 재고 버전을 일괄 재조회
        List<StocktakeLine> lines = stocktakeLineRepository
                .findAllForUpdateByStocktakeIdAndStocktakeOrganizationIdOrderByIdAsc(
                        stocktake.getId(),
                        organizationId
                );

//        6. 조정 대상 실사 상세 선택
        StocktakeLine line = lines.stream()
                .filter(item -> item.getId().equals(request.stocktakeLineId()))
                .findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

//        7. 조정 방향 및 남은 조정 가능 수량 검증
        int quantityDelta = request.quantityDelta();
        line.validateAdjustment(quantityDelta);

        InventoryBalance balance = line.getInventoryBalance();

//        8. 보관 위치 잠금 조회
        StorageLocation location = storageLocalRepository
                .findForUpdateByIdAndWarehouseOrganizationId(
                        balance.getStorageLocation().getId(),
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 상위 트랜잭션에서 미리 로딩된 위치 정보 갱신
        entityManager.refresh(location, LockModeType.PESSIMISTIC_WRITE);


        // 8-1. 재고 증가 조정 시 상품 삭제 여부 검증
        if (quantityDelta > 0) {
            productRepository
                    .findForUpdateByIdAndOrganizationIdAndStatusNot(
                            balance.getInventoryLot().getProduct().getId(),
                            organizationId,
                            InventoryStatus.DELETED
                    )
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        }

        // 9. 재고 잠금 및 최신 데이터 갱신
        entityManager.refresh(balance, LockModeType.PESSIMISTIC_WRITE);

        // 10. 재고 및 창고 소속 검증
        if (!balance.getStorageLocation().getId().equals(location.getId())
                || !location.getWarehouse().getId().equals(stocktake.getWarehouse().getId())
                || !balance.getInventoryLot().getProduct().getOrganization().getId().equals(organizationId)) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

        // 창고 및 보관 위치의 사용 가능 상태 검증
        if (location.getStatus() != InventoryStatus.ACTIVE
                || location.getWarehouse().getStatus() != InventoryStatus.ACTIVE) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        // 11. 실사 이후 외부 재고 변경 여부 검증
        line.validateBalanceVersion();

        // 12. 실제 재고 및 위치 사용량 변경
        changeInventoryQuantity(balance, location, quantityDelta);

        // 13. DB에 변경사항을 반영하고 JPA 재고 버전 갱신
        inventoryBalanceRepository.flush();

        // 14. 누적 조정 수량 및 다음 승인 기대 버전 갱신
        line.applyAdjustment(quantityDelta, balance.getVersion());

        // 15. 재고 조정 승인 기록 저장
        InventoryAdjustment adjustment = inventoryAdjustmentRepository.save(
                request.toEntity(line, approver)
        );

        // 16. 재고 거래 이력 저장
        InventoryTransaction transaction = InventoryTransaction.adjustment(
                balance,
                quantityDelta,
                adjustment.getId(),
                approver
        );

        inventoryTransactionRepository.save(transaction);

        // 17. 모든 실사 상세의 조정이 완료됐는지 확인
        boolean allAdjusted = lines.stream()
                .allMatch(StocktakeLine::isAdjustmentComplete);

        if (allAdjusted) {
            stocktake.markAdjusted();
        }

//        18. 감사로그 이벤트 발행
        eventPublisher.publishEvent(
                new AuditLogEvent(
                        organizationId,
                        userId,
                        "INVENTORY_ADJUSTMENT",
                        "INVENTORY_ADJUSTMENT",
                        adjustment.getId(),
                        "재고 조정 승인 / 실사 상세 ID: "
                                + line.getId() + ", 조정 수량: "
                                + quantityDelta
                )
        );

        return adjustment;
    }
}
