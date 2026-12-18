package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

//        4. 보관 위치 조회 및 비관적 락
        StorageLocation location = storageLocalRepository
                .findForUpdateByIdAndWarehouseOrganizationId(storageLocationId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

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
    }

    private InventoryBalance findOrCreateBalanceForUpdate(InventoryLot lot, StorageLocation location) {
        var existing = inventoryBalanceRepository
                .findForUpdateByInventoryLotIdAndStorageLocationId(lot.getId(), location.getId());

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
}
