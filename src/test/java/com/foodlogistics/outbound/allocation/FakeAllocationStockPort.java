package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/*
 * 테스트 전용 가짜 재고 구현. 실제 어댑터(InventoryAllocationStockAdapter)의 DB 의존 없이 서비스 로직만 확인할 때 쓴다. (@Component 금지)
 * 수량을 메모리에서 관리하고, 실제 구현이 지켜야 할 계약을 흉내 낸다.
 *
 * - 후보 조회·할당·해제는 호출한 쪽의 트랜잭션 안에서만 할 수 있다.
 * - 재고 잠금: 처음 호출한 트랜잭션이 끝날 때까지 다른 트랜잭션은 기다린다. (DB 행 잠금 대용, 전역 잠금 1개)
 * - 롤백: 트랜잭션이 롤백되면 그 트랜잭션이 바꾼 수량을 되돌린다.
 * - 실패 주입: failOnAllocateCall(n)이면 n번째 allocate 호출에서 예외를 던진다. (중간 오류 원복 테스트용)
 *
 * 한계: 실제 DB의 잠금·격리 수준·격리(quarantine) LOT 제외·거래 이력은 확인하지 못한다.
 *       재고 수량과 거래 이력은 실제 어댑터를 쓰는 StockConsistencyFlowTest가 확인한다.
 */
public class FakeAllocationStockPort implements AllocationStockPort {

    // LOT·위치 단위 재고 1건
    public static class Balance {
        private final Long balanceId;
        private final Long lotId;
        private final Long productId;
        private final LocalDate expirationDate;
        private int available;
        private int allocated;

        private Balance(Long balanceId, Long lotId, Long productId, LocalDate expirationDate, int available) {
            this.balanceId = balanceId;
            this.lotId = lotId;
            this.productId = productId;
            this.expirationDate = expirationDate;
            this.available = available;
        }

        public int getAvailable() {
            return available;
        }

        public int getAllocated() {
            return allocated;
        }
    }

    private static final int DEFAULT_MIN_SHIPPABLE_DAYS = 1;
    private static final String DEFAULT_WAREHOUSE = "테스트 창고";
    private static final long LOCK_WAIT_SECONDS = 10;

    private final StockRows stockRows;
    private final Map<Long, Balance> balances = new LinkedHashMap<>();
    private final Map<Long, Integer> minShippableDaysByProduct = new HashMap<>();
    private final Map<Long, StockLocation> locations = new HashMap<>();
    private final ReentrantLock stockLock = new ReentrantLock();
    private int allocateCalls;
    private int failAtCall = -1;
    private int locationCalls;
    private Map<Long, int[]> snapshot = Map.of();

    FakeAllocationStockPort(StockRows stockRows) {
        this.stockRows = stockRows;
    }

    // ---------- 테스트에서 쓰는 준비·확인 메서드 ----------

    public void reset() {
        balances.clear();
        minShippableDaysByProduct.clear();
        locations.clear();
        allocateCalls = 0;
        failAtCall = -1;
        locationCalls = 0;
    }

    // 위치 조회 횟수
    public int locationCalls() {
        return locationCalls;
    }

    public void addLot(long balanceId, long lotId, long productId, LocalDate expirationDate, int available) {
        stockRows.add(balanceId, lotId, productId, expirationDate, available);
        balances.put(balanceId, new Balance(balanceId, lotId, productId, expirationDate, available));
    }

    // 커밋하는 테스트가 만든 실제 재고 행 삭제
    public void removeRowsOf(long organizationId) {
        stockRows.removeOf(organizationId);
    }

    public void minShippableDays(long productId, int days) {
        minShippableDaysByProduct.put(productId, days);
    }

    // n번째 allocate 호출에서 예외를 던진다. 호출 횟수는 이 메서드를 부를 때 0으로 돌아간다.
    public void failOnAllocateCall(int n) {
        this.allocateCalls = 0;
        this.failAtCall = n;
    }

    public Balance balance(long balanceId) {
        return balances.get(balanceId);
    }

    // 위치 코드 지정. 지정하지 않은 balanceId는 위치 코드가 없는 것으로 본다.
    public void locationCode(long balanceId, String code) {
        location(balanceId, DEFAULT_WAREHOUSE, code);
    }

    // 창고 이름까지 지정하는 위치
    public void location(long balanceId, String warehouseName, String code) {
        locations.put(balanceId, new StockLocation(warehouseName, code));
    }

    // ---------- AllocationStockPort ----------

    @Override
    public StockCandidates getCandidatesForUpdate(Long organizationId, Long productId) {
        lockUntilTransactionEnd();
        return candidatesOf(productId);
    }

    // 잠그지 않고 조회한다. 트랜잭션 없이도 부를 수 있다.
    @Override
    public StockCandidates getCandidates(Long organizationId, Long productId) {
        return candidatesOf(productId);
    }

    private StockCandidates candidatesOf(Long productId) {
        List<FefoAllocator.Candidate> candidates = new ArrayList<>();
        for (Balance b : balances.values()) {
            if (b.productId.equals(productId)) {
                candidates.add(new FefoAllocator.Candidate(b.balanceId, b.lotId, b.expirationDate, b.available,
                        locationCodeOf(b.balanceId)));
            }
        }
        int minDays = minShippableDaysByProduct.getOrDefault(productId, DEFAULT_MIN_SHIPPABLE_DAYS);
        return new StockCandidates(minDays, candidates);
    }

    @Override
    public void allocate(Long organizationId, Long userId, Long outboundOrderId, Long inventoryBalanceId, int quantity) {
        lockUntilTransactionEnd();
        allocateCalls++;
        if (allocateCalls == failAtCall) {
            throw new IllegalStateException("재고 반영 중 오류 (테스트용 실패 주입)");
        }
        Balance b = find(inventoryBalanceId);
        if (b.available < quantity) {
            throw new ApiException(ErrorCode.INSUFFICIENT_STOCK);
        }
        b.available -= quantity;
        b.allocated += quantity;
    }

    @Override
    public void release(Long organizationId, Long userId, Long outboundOrderId, Long inventoryBalanceId, int quantity) {
        lockUntilTransactionEnd();
        Balance b = find(inventoryBalanceId);
        if (b.allocated < quantity) {
            throw new IllegalStateException("해제 수량이 할당 수량보다 큽니다.");
        }
        b.allocated -= quantity;
        b.available += quantity;
    }

    @Override
    public Map<Long, StockLocation> getLocations(Long organizationId, Collection<Long> inventoryBalanceIds) {
        locationCalls++;
        Map<Long, StockLocation> result = new HashMap<>();
        for (Long balanceId : inventoryBalanceIds) {
            StockLocation location = locations.get(balanceId);
            if (location != null) {
                result.put(balanceId, location);
            }
        }
        return result;
    }

    @Override
    public Map<Long, LocalDate> getLotExpirations(Long organizationId, Collection<Long> inventoryLotIds) {
        Map<Long, LocalDate> result = new HashMap<>();
        for (Balance b : balances.values()) {
            if (inventoryLotIds.contains(b.lotId)) {
                result.put(b.lotId, b.expirationDate);
            }
        }
        return result;
    }

    @Override
    public Map<Long, String> getLotNumbers(Long organizationId, Collection<Long> inventoryLotIds) {
        Map<Long, String> result = new HashMap<>();
        for (Balance b : balances.values()) {
            if (inventoryLotIds.contains(b.lotId)) {
                result.put(b.lotId, "LOT-" + b.lotId);
            }
        }
        return result;
    }

    // ---------- 내부 ----------

    private String locationCodeOf(Long balanceId) {
        StockLocation location = locations.get(balanceId);
        return location == null ? null : location.locationCode();
    }

    private Balance find(Long balanceId) {
        Balance b = balances.get(balanceId);
        if (b == null) {
            throw new IllegalStateException("없는 위치 재고입니다: " + balanceId);
        }
        return b;
    }

    // 트랜잭션이 끝날 때까지 재고를 잠근다. 롤백되면 잠그기 전 수량으로 되돌린다.
    private void lockUntilTransactionEnd() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("재고 변경은 트랜잭션 안에서만 할 수 있습니다.");
        }
        if (stockLock.isHeldByCurrentThread()) {
            return;
        }
        boolean locked;
        try {
            locked = stockLock.tryLock(LOCK_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("재고 잠금 대기 중 중단되었습니다.", e);
        }
        if (!locked) {
            throw new IllegalStateException("재고 잠금 대기 시간을 넘었습니다.");
        }
        snapshot = takeSnapshot();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                try {
                    if (status == STATUS_ROLLED_BACK) {
                        restore(snapshot);
                    }
                } finally {
                    stockLock.unlock();
                }
            }
        });
    }

    private Map<Long, int[]> takeSnapshot() {
        Map<Long, int[]> copy = new HashMap<>();
        balances.forEach((id, b) -> copy.put(id, new int[]{b.available, b.allocated}));
        return copy;
    }

    private void restore(Map<Long, int[]> saved) {
        saved.forEach((id, values) -> {
            Balance b = balances.get(id);
            if (b != null) {
                b.available = values[0];
                b.allocated = values[1];
            }
        });
    }
}
