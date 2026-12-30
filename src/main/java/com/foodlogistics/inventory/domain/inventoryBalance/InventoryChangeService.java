package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryChangeService {

    private final InventoryLotRepository inventoryLotRepository;
    private final StorageLocalRepository storageLocalRepository;
    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher eventPublisher;
    private final ProductRepository productRepository;
    private final Clock clock;

    @Transactional
    public void putaway(
            Long organizationId,
            Long inventoryLotId,
            Long storageLocationId,
            int quantity,
            Long putawayLineId,
            Long userId
    ) {
//        1. 적치수량 및 참조 ID 검증
        if (quantity <= 0 || putawayLineId == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

//        2. 처리자 조회 및 조직 검증
        User user = userRepository.findById(userId)
                .filter(u -> u.getOrganization() != null &&
                        organizationId.equals(u.getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

//        3. LOT 조회
        InventoryLot lot = inventoryLotRepository
                .findByIdAndProductOrganizationId(inventoryLotId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 4. 보관 위치 조회 및 비관적 락
        StorageLocation location = storageLocalRepository
                .findForUpdateByIdAndWarehouseOrganizationId(
                        storageLocationId,
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 4-1. 상품 삭제와 적치 간 동시 변경 방지
        validateProductForUpdate(
                lot.getProduct().getId(),
                organizationId
        );

//        5. 삭제된 창고 및 위치 검증
        if (location.getStatus() == InventoryStatus.DELETED ||
                location.getWarehouse().getStatus() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

//        6. 창고 사용 가능 여부 검증
        if (location.getWarehouse().getStatus() != InventoryStatus.ACTIVE) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

//        7. 보관 유형 및 용량 검증 (더티 체킹)
        location.validatePutaway(lot.getProduct().getStorageType());
        location.increaseUsedCapacity(quantity);

//        8. 기존 재고 조회 또는 신규 생성
        InventoryBalance balance = findOrCreateBalanceForUpdate(lot, location);

//        9. 가용 재고 증가
        balance.increaseAvailable(quantity);
        InventoryBalance savedBalance = inventoryBalanceRepository.save(balance);

//        10. 거래 이력 생성 및 저장
        InventoryTransaction transaction = InventoryTransaction.putaway(
                savedBalance,
                quantity,
                putawayLineId,
                user
        );

        inventoryTransactionRepository.save(transaction);

        // 입고 적치로 가용 재고가 증가한 이력을 남긴다.
        publishAudit(
                organizationId,
                userId,
                "INVENTORY_PUTAWAY",
                savedBalance.getId(),
                "적치 수량: " + quantity
        );
    }

    // 반품 재입고와 거래 이력 기록
    @Transactional
    public void returnRestock(
            Long organizationId,
            Long inventoryLotId,
            Long storageLocationId,
            int quantity,
            Long returnOrderId,
            Long userId
    ) {
        if (quantity <= 0 || returnOrderId == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        User user = userRepository.findById(userId)
                .filter(u -> u.getOrganization() != null && organizationId.equals(u.getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        InventoryLot lot = inventoryLotRepository.findByIdAndProductOrganizationId(inventoryLotId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (lot.getExpirationDate().isBefore(LocalDate.now(clock))) {
            throw new ApiException(ErrorCode.INVALID_STATE, "만료된 LOT는 재입고할 수 없습니다");
        }

        StorageLocation location = storageLocalRepository
                .findForUpdateByIdAndWarehouseOrganizationId(
                        storageLocationId,
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 반품 재입고 시 상품 삭제 여부 검증
        validateProductForUpdate(
                lot.getProduct().getId(),
                organizationId
        );

        // 창고 활성 상태 검증 (복구)
        if (location.getWarehouse().getStatus() != InventoryStatus.ACTIVE) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        location.validatePutaway(lot.getProduct().getStorageType());
        location.increaseUsedCapacity(quantity);

        InventoryBalance balance = findOrCreateBalanceForUpdate(lot, location);
        InventoryBalance savedBalance = inventoryBalanceRepository.save(balance);
        savedBalance.increaseAvailable(quantity);
        inventoryTransactionRepository.save(
                InventoryTransaction.returnRestock(
                        savedBalance,
                        quantity,
                        returnOrderId,
                        user
                )
        );

        // 반품 재입고로 가용 재고가 증가한 이력을 남긴다.
        publishAudit(
                organizationId,
                userId,
                "INVENTORY_RETURN_RESTOCKED",
                savedBalance.getId(),
                "반품 재입고 수량: " + quantity
        );
    }

    @Transactional
    public void returnQuarantine(
            Long organizationId,
            Long inventoryLotId,
            Long storageLocationId,
            int quantity,
            Long returnOrderId,
            Long userId
    ) {
        if (quantity <= 0 || returnOrderId == null) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }
        User user = userRepository.findById(userId)
                .filter(u -> u.getOrganization() != null && organizationId
                        .equals(u.getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        InventoryLot lot = inventoryLotRepository
                .findByIdAndProductOrganizationId(inventoryLotId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        StorageLocation location = storageLocalRepository
                .findForUpdateByIdAndWarehouseOrganizationId(
                        storageLocationId,
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 반품 격리 입고 시 상품 삭제 여부 검증
        validateProductForUpdate(
                lot.getProduct().getId(),
                organizationId
        );

        if (location.getWarehouse().getStatus() != InventoryStatus.ACTIVE) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        location.validatePutaway(lot.getProduct().getStorageType());
        location.increaseUsedCapacity(quantity);
        InventoryBalance balance = findOrCreateBalanceForUpdate(lot, location);
        InventoryBalance savedBalance = inventoryBalanceRepository.save(balance);
        savedBalance.increaseQuarantined(quantity);

        inventoryTransactionRepository.save(
                InventoryTransaction.returnQuarantine(
                        savedBalance,
                        quantity,
                        returnOrderId,
                        user
                )
        );

        // 반품 상품이 격리 재고로 들어간 이력을 남긴다.
        publishAudit(
                organizationId,
                userId,
                "INVENTORY_RETURN_QUARANTINED",
                savedBalance.getId(),
                "반품 격리 수량: " + quantity
        );
    }

    // 반품 격리 재고 폐기
    @Transactional
    public void disposeReturnQuarantine(
            Long organizationId,
            Long inventoryLotId,
            Long storageLocationId,
            int quantity,
            Long returnOrderId,
            Long userId
    ) {
        User user = findUserInOrganization(organizationId, userId);
        Long balanceId = inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(inventoryLotId, storageLocationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND))
                .getId();
        // 조직 확인과 위치·재고 잠금
        InventoryBalance balance = findBalanceForDisposal(organizationId, balanceId);

        if (inventoryTransactionRepository.sumReturnQuarantinedAt(returnOrderId, balanceId) < quantity) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "이 위치에 남은 해당 반품의 격리 수량이 부족합니다");
        }
        balance.decreaseQuarantined(quantity);
        balance.getStorageLocation().decreaseUsedCapacity(quantity);

        inventoryTransactionRepository.save(
                InventoryTransaction.returnQuarantineDisposal(balance, quantity, returnOrderId, user));

        publishAudit(
                organizationId,
                userId,
                "INVENTORY_RETURN_QUARANTINE_DISPOSED",
                balance.getId(),
                "반품 격리분 폐기 수량: " + quantity
        );
    }

    // 만료 LOT의 가용 재고를 폐기 대기 격리 재고로 이동한다.
    @Transactional
    public void quarantineExpiredInventory(
            Long organizationId,
            Long inventoryBalanceId,
            int quantity,
            Long disposalRequestId,
            Long userId
    ) {
        User user = findUserInOrganization(organizationId, userId);
        InventoryBalance balance = findBalanceForDisposal(organizationId, inventoryBalanceId);

        validateExpiredLot(balance);
        balance.quarantineAvailable(quantity);

        inventoryTransactionRepository.save(
                InventoryTransaction.expiredLotQuarantine(
                        balance,
                        quantity,
                        disposalRequestId,
                        user
                )
        );

        // 만료 재고를 폐기 대기 격리 재고로 옮긴 이력을 남긴다.
        publishAudit(
                organizationId,
                userId,
                "INVENTORY_EXPIRED_QUARANTINED",
                balance.getId(),
                "만료 재고 격리 수량: " + quantity
        );
    }

    // 격리된 만료 LOT를 부분 또는 전량 폐기한다.
    @Transactional
    public void disposeExpiredInventory(
            Long organizationId,
            Long inventoryBalanceId,
            int quantity,
            Long disposalRequestId,
            Long userId
    ) {
        User user = findUserInOrganization(organizationId, userId);
        InventoryBalance balance = findBalanceForDisposal(organizationId, inventoryBalanceId);

        validateExpiredLot(balance);
        balance.decreaseQuarantined(quantity);
        balance.getStorageLocation().decreaseUsedCapacity(quantity);

        inventoryTransactionRepository.save(
                InventoryTransaction.expiredLotDisposal(
                        balance,
                        quantity,
                        disposalRequestId,
                        user
                )
        );

        // 격리된 만료 재고를 실제 폐기한 이력을 남긴다.
        publishAudit(
                organizationId,
                userId,
                "INVENTORY_EXPIRED_DISPOSED",
                balance.getId(),
                "만료 재고 폐기 수량: " + quantity
        );
    }

    private User findUserInOrganization(Long organizationId, Long userId) {
        return userRepository.findById(userId)
                .filter(user -> user.getOrganization() != null
                        && organizationId.equals(user.getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    private InventoryBalance findBalanceForDisposal(Long organizationId, Long inventoryBalanceId) {
        InventoryBalance balance = inventoryBalanceRepository.findById(inventoryBalanceId)
                .filter(item -> organizationId.equals(
                        item.getInventoryLot().getProduct().getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 적치와 같은 잠금 순서로 위치를 먼저 잠가 교착 가능성을 줄인다.
        storageLocalRepository.findForUpdateByIdAndWarehouseOrganizationId(
                        balance.getStorageLocation().getId(),
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        entityManager.refresh(balance, LockModeType.PESSIMISTIC_WRITE);
        return balance;
    }

    private void validateExpiredLot(InventoryBalance balance) {
        if (!balance.getInventoryLot().getExpirationDate().isBefore(LocalDate.now(clock))) {
            throw new ApiException(ErrorCode.INVALID_STATE, "만료된 LOT만 폐기할 수 있습니다");
        }
    }

    private InventoryBalance findOrCreateBalanceForUpdate(InventoryLot lot, StorageLocation location) {
        var existing = inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(lot.getId(), location.getId());

        if (existing.isPresent()) {
            // 상위 트랜잭션이 미리 읽은 수량과 버전도 잠금 시점의 값으로 갱신한다.
            InventoryBalance balance = existing.get();
            entityManager.refresh(balance, LockModeType.PESSIMISTIC_WRITE);
            return balance;
        }

        // 일반 조회의 스냅샷 이후 다른 요청이 생성한 행이 있는지 잠금 조회로 확인한다.
        return inventoryBalanceRepository
                .findForUpdateByInventoryLotIdAndStorageLocationId(lot.getId(), location.getId())
                .orElseGet(() -> InventoryBalance.builder()
                        .inventoryLot(lot)
                        .storageLocation(location)
                        .build());
    }

    // 재고 엔터티를 대상으로 감사 로그 이벤트를 발행한다.
    private void publishAudit(
            Long organizationId,
            Long userId,
            String action,
            Long inventoryBalanceId,
            String summary
    ) {
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                action,
                "InventoryBalance",
                inventoryBalanceId,
                summary
        ));
    }

    // 재고 증가 전 상품 잠금 및 삭제 상태 검증
    private void validateProductForUpdate(
            Long productId,
            Long organizationId
    ) {
        productRepository
                .findForUpdateByIdAndOrganizationIdAndStatusNot(
                        productId,
                        organizationId,
                        InventoryStatus.DELETED
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }
}
