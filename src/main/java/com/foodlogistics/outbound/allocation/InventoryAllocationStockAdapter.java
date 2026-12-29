package com.foodlogistics.outbound.allocation;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

// 실제 재고 기반 할당 포트. 호출하는 쪽 트랜잭션 안에서만 동작한다.
@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class InventoryAllocationStockAdapter implements AllocationStockPort {
    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final InventoryLotRepository inventoryLotRepository;

    @Override
    public StockCandidates getCandidatesForUpdate(Long organizationId, Long productId) {
        // 번호로 한 행씩 잠금. 조건이나 번호 목록(IN)으로 한 번에 잠그면 MySQL이 다른 상품 재고까지 잠글 수 있음
        List<InventoryBalance> locked = inventoryBalanceRepository.findCandidateIds(organizationId, productId).stream()
                .map(id -> lockBalance(organizationId, id))
                .filter(balance -> balance.getAvailableQuantity() > 0)
                .toList();
        return toStockCandidates(organizationId, productId, locked);
    }

    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public StockCandidates getCandidates(Long organizationId, Long productId) {
        // 잠그지 않고 조회. 조건은 잠금 조회와 같은 쿼리를 쓴다.
        return toStockCandidates(organizationId, productId,
                inventoryBalanceRepository.findCandidates(organizationId, productId));
    }

    // 잠금 조회와 잠금 없는 조회가 같은 변환을 쓴다.
    private StockCandidates toStockCandidates(Long organizationId, Long productId, List<InventoryBalance> balances) {
        List<FefoAllocator.Candidate> candidates = balances.stream()
                .filter(this::isAllocatable)
                .map(balance -> new FefoAllocator.Candidate(
                        balance.getId(),
                        balance.getInventoryLot().getId(),
                        balance.getInventoryLot().getExpirationDate(),
                        balance.getAvailableQuantity(),
                        balance.getStorageLocation().getCode()))
                .toList();
        // 후보가 없어도 정책값은 돌려줘야 하므로 상품을 따로 조회
        Product product = productRepository.findByIdAndOrganizationId(productId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "상품을 찾을 수 없습니다."));
        return new StockCandidates(product.getMinShippableDays(), candidates);
    }

    // 사용 중인 위치와 창고, 삭제되지 않은 상품
    private boolean isAllocatable(InventoryBalance balance) {
        return balance.getStorageLocation().getStatus() == InventoryStatus.ACTIVE
                && balance.getStorageLocation().getWarehouse().getStatus() == InventoryStatus.ACTIVE
                && balance.getInventoryLot().getProduct().getStatus() != InventoryStatus.DELETED;
    }

    // 가용 수량을 할당 수량으로 옮기고 이력 저장
    @Override
    public void allocate(Long organizationId, Long userId, Long outboundOrderId, Long inventoryBalanceId, int quantity) {
        InventoryBalance balance = lockBalance(organizationId, inventoryBalanceId);
        User user = findUser(organizationId, userId);
        balance.allocate(quantity);
        inventoryTransactionRepository.save(InventoryTransaction.allocation(balance, quantity, outboundOrderId, user));
    }

    // 할당 수량을 가용 수량으로 되돌리고 이력 저장
    @Override
    public void release(Long organizationId, Long userId, Long outboundOrderId, Long inventoryBalanceId, int quantity) {
        InventoryBalance balance = lockBalance(organizationId, inventoryBalanceId);
        User user = findUser(organizationId, userId);
        balance.releaseAllocation(quantity);
        inventoryTransactionRepository.save(InventoryTransaction.release(balance, quantity, outboundOrderId, user));
    }

    // 다른 조직 재고는 결과에서 뺀다.
    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public Map<Long, StockLocation> getLocations(Long organizationId, Collection<Long> inventoryBalanceIds) {
        return inventoryBalanceRepository.findAllById(inventoryBalanceIds).stream()
                .filter(balance -> isOwnedBy(balance, organizationId))
                .collect(Collectors.toMap(
                        InventoryBalance::getId,
                        balance -> new StockLocation(
                                balance.getStorageLocation().getWarehouse().getName(),
                                balance.getStorageLocation().getCode())));
    }

    // 재고를 잠그며 읽고 조직 소속을 확인
    private InventoryBalance lockBalance(Long organizationId, Long inventoryBalanceId) {
        InventoryBalance balance = inventoryBalanceRepository.findForUpdateById(inventoryBalanceId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "재고를 찾을 수 없습니다."));
        if (!isOwnedBy(balance, organizationId)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "재고를 찾을 수 없습니다.");
        }
        return balance;
    }

    // 재고의 조직 소속 확인
    private boolean isOwnedBy(InventoryBalance balance, Long organizationId) {
        return organizationId.equals(balance.getInventoryLot().getProduct().getOrganization().getId());
    }

    // 처리자 조회와 조직 확인
    private User findUser(Long organizationId, Long userId) {
        return userRepository.findById(userId)
                .filter(user -> user.getOrganization() != null && organizationId.equals(user.getOrganization().getId()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "처리자를 찾을 수 없습니다."));
    }

    // 다른 조직의 LOT는 조회 단계에서 제외된다.
    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public Map<Long, LocalDate> getLotExpirations(Long organizationId, Collection<Long> inventoryLotIds) {
        if (inventoryLotIds.isEmpty()) {
            return Map.of();
        }
        return inventoryLotRepository.findAllByIdInAndProductOrganizationId(inventoryLotIds, organizationId).stream()
                .collect(Collectors.toMap(InventoryLot::getId, InventoryLot::getExpirationDate));
    }

    // 다른 조직의 LOT는 조회 단계에서 제외된다.
    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public Map<Long, String> getLotNumbers(Long organizationId, Collection<Long> inventoryLotIds) {
        if (inventoryLotIds.isEmpty()) {
            return Map.of();
        }
        return inventoryLotRepository.findAllByIdInAndProductOrganizationId(inventoryLotIds, organizationId).stream()
                .collect(Collectors.toMap(InventoryLot::getId, InventoryLot::getLotNumber));
    }
}
