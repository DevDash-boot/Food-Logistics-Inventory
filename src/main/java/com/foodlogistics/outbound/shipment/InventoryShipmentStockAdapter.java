package com.foodlogistics.outbound.shipment;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class InventoryShipmentStockAdapter implements ShipmentStockPort {
    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final UserRepository userRepository;
    private final StorageLocalRepository storageLocalRepository;
    private final EntityManager entityManager;

    // 재고를 잠그며 LOT 유통기한과 상품의 출고 기준 일수를 읽는다.
    @Override
    public LotInfo getLotForUpdate(Long organizationId, Long inventoryBalanceId) {
        InventoryLot lot = lockBalance(organizationId, inventoryBalanceId).getInventoryLot();
        return new LotInfo(lot.getExpirationDate(), lot.getProduct().getMinShippableDays());
    }

    // 할당 수량을 차감하고 덜 나간 수량은 가용으로 되돌리며 거래 이력을 남긴다.
    @Override
    public void ship(Long organizationId, Long userId, Long outboundOrderId,
                     Long inventoryBalanceId, int allocatedQuantity, int shippedQuantity) {
        InventoryBalance balance = lockBalance(organizationId, inventoryBalanceId);
        User user = findUser(organizationId, userId);
        balance.ship(allocatedQuantity, shippedQuantity);
        if (shippedQuantity > 0) {
            // 실출고 수량만큼 보관 위치 사용량 차감
            StorageLocation location = storageLocalRepository.findForUpdateByIdAndWarehouseOrganizationId(
                            balance.getStorageLocation().getId(), organizationId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
            entityManager.refresh(location, LockModeType.PESSIMISTIC_WRITE);
            location.decreaseUsedCapacity(shippedQuantity);
            inventoryTransactionRepository.save(
                    InventoryTransaction.shipment(balance, shippedQuantity, outboundOrderId, user));
        }
        if (allocatedQuantity > shippedQuantity) {
            inventoryTransactionRepository.save(InventoryTransaction.release(
                    balance, allocatedQuantity - shippedQuantity, outboundOrderId, user));
        }
    }

    // 재고를 잠그며 읽고 조직 소속을 확인
    private InventoryBalance lockBalance(Long organizationId, Long inventoryBalanceId) {
        InventoryBalance balance = inventoryBalanceRepository.findForUpdateById(inventoryBalanceId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "재고를 찾을 수 없습니다."));
        Long ownerId = balance.getInventoryLot().getProduct().getOrganization().getId();
        if (!organizationId.equals(ownerId)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "재고를 찾을 수 없습니다.");
        }
        return balance;
    }

    // 처리자 조회와 조직 확인
    private User findUser(Long organizationId, Long userId) {
        return userRepository.findById(userId)
                .filter(user -> user.getOrganization() != null && organizationId.equals(user.getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "처리자를 찾을 수 없습니다."));
    }
}
