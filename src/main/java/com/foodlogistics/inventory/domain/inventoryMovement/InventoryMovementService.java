package com.foodlogistics.inventory.domain.inventoryMovement;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.common.InventoryPagination;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.inventoryMovement.dto.InventoryMovementRequest;
import com.foodlogistics.inventory.domain.inventoryMovement.dto.InventoryMovementResponse;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class InventoryMovementService {

    private final InventoryMovementRepository inventoryMovementRepository;
    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final InventoryLotRepository inventoryLotRepository;
    private final StorageLocalRepository storageLocalRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final EntityManager entityManager;
    private final InventoryTransactionRepository inventoryTransactionRepository;
    private final Clock clock;

    //    재고 이동요청 등록
    @Transactional
    public InventoryMovement addMovement(
            Long organizationId,
            Long userId,
            InventoryMovementRequest.AddMovement request
    ) {
        // 1. 출발 위치와 도착 위치 동일 여부 검증
        if (request.fromLocationId().equals(request.toLocationId())) {
            throw new ApiException(
                    ErrorCode.INVALID_REQUEST,
                    "출발 위치와 도착 위치는 달라야 합니다."
            );
        }

        // 2. 요청자 조회 및 조직 검증
        User requestedBy = findUser(userId, organizationId);

        // 3. LOT 조회 및 조직 검증
        InventoryLot inventoryLot = inventoryLotRepository
                .findByIdAndProductOrganizationId(
                        request.inventoryLotId(),
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 4. 출발 위치 및 도착 위치 조회
        StorageLocation fromLocation = findLocation(
                request.fromLocationId(),
                organizationId
        );

        StorageLocation toLocation = findLocation(
                request.toLocationId(),
                organizationId
        );

        // 5~6. 이동 가능 조건 검증
        validateMovement(
                inventoryLot,
                fromLocation,
                toLocation
        );

        // 7~8. 가용재고 및 도착 위치 용량 검증
        validateStockAndCapacity(
                inventoryLot,
                fromLocation,
                toLocation,
                request.quantity()
        );

        // 9. 이동 요청 저장
        InventoryMovement movement = inventoryMovementRepository.save(
                request.toEntity(
                        inventoryLot,
                        fromLocation,
                        toLocation,
                        requestedBy,
                        LocalDateTime.now(clock)
                )
        );

        eventPublisher.publishEvent(
                new AuditLogEvent(
                        organizationId,
                        userId,
                        "INVENTORY_MOVEMENT_REQUESTED",
                        "INVENTORY_MOVEMENT",
                        movement.getId(),
                        "재고 이동 요청 / LOT ID : "
                                + inventoryLot.getId()
                                + ", 이동 수량 : "
                                + movement.getQuantity()
                )
        );

        return movement;
    }

    //    재고 이동 시작
    @Transactional
    public InventoryMovement startMovement(
            Long organizationId,
            Long userId,
            Long movementId
    ) {

//        1. 이동 작업 잠금 조회
        InventoryMovement movement = findMovementForUpdate(movementId, organizationId);

//        2. 이동 시작 가능 상태검증
        if (movement.getStatus() != InventoryMovementStatus.REQUESTED) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

//        3. 이동 시작 가능 상태 검증
        User startedBy = findUser(userId, organizationId);

        // 4. 이동 대상 LOT 및 보관 위치 조회
        InventoryLot inventoryLot = movement.getInventoryLot();

        StorageLocation fromLocation = findLocation(
                movement.getFromLocation().getId(),
                organizationId
        );

        StorageLocation toLocation = findLocation(
                movement.getToLocation().getId(),
                organizationId
        );

//        5. 이동 가능 조건 재검증
        validateMovement(inventoryLot, fromLocation, toLocation);

        // 6. 가용재고 및 도착 위치 용량 재검증
        validateStockAndCapacity(
                inventoryLot,
                fromLocation,
                toLocation,
                movement.getQuantity()
        );

        // 7. 이동 시작 상태 변경
        movement.start(startedBy, LocalDateTime.now(clock));

        // 8. 감사 로그 발행
        eventPublisher.publishEvent(
                new AuditLogEvent(
                        organizationId,
                        userId,
                        "INVENTORY_MOVEMENT_STARTED",
                        "INVENTORY_MOVEMENT",
                        movement.getId(),
                        "재고 이동 시작 / LOT ID: "
                                + inventoryLot.getId()
                                + ", 이동 수량: "
                                + movement.getQuantity()
                )
        );

        return movement;
    }

    //    사용자에 의한 재고 이동 취소
    @Transactional
    public InventoryMovement cancelMovement(
            Long organizationId,
            Long userId,
            Long movementId
    ) {
//        1. 이동작업 잠금 조회
        InventoryMovement movement =
                findMovementForUpdate(movementId, organizationId);

        // 2. 이동 취소자 조회
        User cancelledBy = findUser(userId, organizationId);

//        이동 취소 및 상태 검증
        movement.cancel(cancelledBy, LocalDateTime.now(clock));

        // 4. 감사 로그 발행
        eventPublisher.publishEvent(
                new AuditLogEvent(
                        organizationId,
                        userId,
                        "INVENTORY_MOVEMENT_CANCELLED",
                        "INVENTORY_MOVEMENT",
                        movement.getId(),
                        "재고 이동 수동 취소 / LOT ID: "
                                + movement.getInventoryLot().getId()
                                + ", 이동 수량: "
                                + movement.getQuantity()
                )
        );

        return movement;
    }

    // 조직에 속한 보관 위치 조회
    private StorageLocation findLocation(
            Long locationId,
            Long organizationId
    ) {
        return storageLocalRepository
                .findByIdAndWarehouseOrganizationId(
                        locationId,
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

//    재고 이동 완료
    @Transactional
    public InventoryMovement completeMovement(
            Long organizationId,
            Long userId,
            Long movementId
    ) {
        // 1. 이동 작업 잠금 조회
        InventoryMovement movement =
                findMovementForUpdate(movementId, organizationId);

        // 2. 이동 완료 가능 상태 검증
        if (movement.getStatus() != InventoryMovementStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        // 3. 이동 완료 처리자 조회
        User completedBy = findUser(userId, organizationId);

        // 4. 출발·도착 위치 비관적 락 획득
        LockedLocations locations =
                lockLocations(movement, organizationId);

        // 5. 이동 가능 조건 재검증
        validateMovement(
                movement.getInventoryLot(),
                locations.fromLocation(),
                locations.toLocation()
        );

        // 6. 출발·도착 재고 비관적 락 획득
        LockedBalances balances =
                lockBalances(movement, locations, organizationId);

        int quantity = movement.getQuantity();

        // 7. 출발지 가용재고 부족 시 자동 취소
        if (balances.fromBalance().getAvailableQuantity() < quantity) {
            return autoCancelMovement(
                    movement,
                    MovementCancelReason.INSUFFICIENT_STOCK,
                    organizationId,
                    userId
            );
        }

        // 8. 도착지 보관 용량 부족 시 자동 취소
        StorageLocation toLocation = locations.toLocation();

        if (quantity > toLocation.getCapacity() - toLocation.getUsedCapacity()) {
            return autoCancelMovement(
                    movement,
                    MovementCancelReason.INSUFFICIENT_CAPACITY,
                    organizationId,
                    userId
            );
        }

        // 9. 실제 재고 및 보관 위치 사용량 변경
        InventoryBalance toBalance = moveInventory(
                movement,
                locations,
                balances
        );

        // 10. 출발·도착 거래 이력 저장
        saveMovementTransactions(
                movement,
                balances.fromBalance(),
                toBalance,
                completedBy
        );

        // 11. 이동 완료 상태 변경
        movement.complete(completedBy, LocalDateTime.now(clock));

        // 12. 감사 로그 발행
        eventPublisher.publishEvent(
                new AuditLogEvent(
                        organizationId,
                        userId,
                        "INVENTORY_MOVEMENT_COMPLETED",
                        "INVENTORY_MOVEMENT",
                        movement.getId(),
                        "재고 이동 완료 / LOT ID: "
                                + movement.getInventoryLot().getId()
                                + ", 이동 수량: "
                                + movement.getQuantity()
                )
        );

        return movement;
    }

    // 재고 이동 이력 조회
    public PageResponse<InventoryMovementResponse.HistoryItem> getMovementHistory(
            Long organizationId,
            LocalDate requestedFrom,
            LocalDate requestedTo,
            Long productId,
            String lotNumber,
            InventoryMovementStatus status,
            Long userId,
            int page
    ) {
        return getMovementHistory(organizationId, requestedFrom, requestedTo, productId, lotNumber, status, userId, page, InventoryPagination.PAGE_SIZE);
    }

    public PageResponse<InventoryMovementResponse.HistoryItem> getMovementHistory(
            Long organizationId,
            LocalDate requestedFrom,
            LocalDate requestedTo,
            Long productId,
            String lotNumber,
            InventoryMovementStatus status,
            Long userId,
            int page,
            int size
    ) {
        // 1. 페이지 번호 검증
        if (page < 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        // 2. 이동 요청일 검색 범위 검증
        if (requestedFrom != null && requestedTo != null
                && requestedFrom.isAfter(requestedTo)) {
            throw new ApiException(
                    ErrorCode.INVALID_REQUEST,
                    "조회 시작일은 종료일보다 늦을 수 없습니다."
            );
        }

        // 3. 조회 시작일 변환
        LocalDateTime fromDateTime = requestedFrom != null
                ? requestedFrom.atStartOfDay()
                : null;

        // 4. 조회 종료일의 다음 날 0시로 변환
        LocalDateTime toDateTime = requestedTo != null
                ? requestedTo.plusDays(1).atStartOfDay()
                : null;

        // 5. LOT 번호 공백 처리
        String normalizedLotNumber =
                lotNumber == null || lotNumber.isBlank()
                        ? null
                        : lotNumber.strip();

        // 6. 페이지네이션 설정
        Pageable pageable = PageRequest.of(
                page,
                size
        );

        // 7. 이동 이력 조회 및 DTO 변환
        Page<InventoryMovementResponse.HistoryItem> movements =
                inventoryMovementRepository.searchMovements(
                        organizationId,
                        fromDateTime,
                        toDateTime,
                        productId,
                        normalizedLotNumber,
                        status,
                        userId,
                        pageable
                ).map(InventoryMovementResponse.HistoryItem::from);

        // 8. 공통 페이지 응답 반환
        return PageResponse.from(movements);
    }

    // 창고, 보관 위치, 상품 및 LOT 이동 가능 여부 검증
    private void validateMovement(
            InventoryLot inventoryLot,
            StorageLocation fromLocation,
            StorageLocation toLocation
    ) {

        // 삭제된 상품, 창고 및 보관 위치 접근 차단
        if (inventoryLot.getProduct().getStatus() == InventoryStatus.DELETED
                || fromLocation.getStatus() == InventoryStatus.DELETED
                || toLocation.getStatus() == InventoryStatus.DELETED
                || fromLocation.getWarehouse().getStatus() == InventoryStatus.DELETED
                || toLocation.getWarehouse().getStatus() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

        // 동일 창고 내 이동만 허용
        if (!fromLocation.getWarehouse().getId()
                .equals(toLocation.getWarehouse().getId())) {
            throw new ApiException(
                    ErrorCode.INVALID_REQUEST,
                    "동일한 창고 내에서만 재고를 이동할 수 있습니다."
            );
        }

        // 창고 활성 상태 검증
        if (fromLocation.getWarehouse().getStatus() != InventoryStatus.ACTIVE) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "사용할 수 없는 창고입니다."
            );
        }

        // 유통기한 만료 재고 이동 차단
        LocalDate today = LocalDate.now(clock);

        if (inventoryLot.getExpirationDate().isBefore(today)) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "유통기한이 만료된 재고는 이동할 수 없습니다."
            );
        }

        // 출발·도착 위치 활성 상태 및 상품 보관 유형 검증
        fromLocation.validatePutaway(
                inventoryLot.getProduct().getStorageType()
        );

        toLocation.validatePutaway(
                inventoryLot.getProduct().getStorageType()
        );
    }

    // 출발 위치 가용재고 및 도착 위치 잔여 용량 검증
    private void validateStockAndCapacity(
            InventoryLot inventoryLot,
            StorageLocation fromLocation,
            StorageLocation toLocation,
            int quantity
    ) {

        // 이동 수량 검증
        if (quantity <= 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        // 출발 위치 재고 조회
        InventoryBalance balance = inventoryBalanceRepository
                .findByInventoryLotIdAndStorageLocationId(
                        inventoryLot.getId(),
                        fromLocation.getId()
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 가용재고 부족 검증
        if (balance.getAvailableQuantity() < quantity) {
            throw new ApiException(
                    ErrorCode.INSUFFICIENT_STOCK,
                    "출발 위치의 가용재고가 부족합니다."
            );
        }

        // 도착 위치 잔여 용량 검증
        if (quantity > toLocation.getCapacity()
                - toLocation.getUsedCapacity()) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "도착 위치의 보관 가능 용량이 부족합니다."
            );
        }
    }

    // 로그인 사용자 조회 및 조직 검증
    private User findUser(Long userId, Long organizationId) {
        return userRepository.findById(userId)
                .filter(user -> user.getOrganization() != null
                        && organizationId.equals(
                        user.getOrganization().getId()
                ))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    // 이동 작업 비관적 락 조회 및 조직 검증
    private InventoryMovement findMovementForUpdate(
            Long movementId,
            Long organizationId
    ) {
        return inventoryMovementRepository
                .findForUpdateByIdAndInventoryLotProductOrganizationId(
                        movementId,
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    // 재고 또는 보관 용량 부족에 따른 자동 취소 처리
    private InventoryMovement autoCancelMovement(
            InventoryMovement movement,
            MovementCancelReason cancelReason,
            Long organizationId,
            Long userId
    ) {

        // 1. 이동 취소 상태 및 취소 사유 기록
        movement.autoCancel(cancelReason, LocalDateTime.now(clock));

        // 2. 자동 취소 감사 로그 발행
        eventPublisher.publishEvent(
                new AuditLogEvent(
                        organizationId,
                        userId,
                        "INVENTORY_MOVEMENT_AUTO_CANCELLED",
                        "INVENTORY_MOVEMENT",
                        movement.getId(),
                        "재고 이동 자동 취소 / LOT ID: "
                                + movement.getInventoryLot().getId()
                                + ", 취소 사유: "
                                + cancelReason.getDescription()
                )
        );

        // 3. 예외를 발생시키지 않고 취소 결과 반환
        return movement;
    }

    // 조직에 속한 보관 위치 비관적 락 조회
    private StorageLocation findLocationForUpdate(
            Long locationId,
            Long organizationId
    ) {
        // 1. 보관 위치 비관적 락 획득
        StorageLocation lockedLocation = storageLocalRepository
                .findForUpdateByIdAndWarehouseOrganizationId(
                        locationId,
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 2. 기존 영속성 컨텍스트에 남아 있는 위치 객체 분리
        entityManager.detach(lockedLocation);

        // 3. 잠금을 유지한 상태에서 최신 보관 위치 재조회
        return storageLocalRepository
                .findForUpdateByIdAndWarehouseOrganizationId(
                        locationId,
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    // 잠금 획득이 완료된 출발 위치와 도착 위치
    // Service 내부에서 위치 객체 2개를 같이 반환하기 위한 용도
    private record LockedLocations(
            StorageLocation fromLocation,
            StorageLocation toLocation
    ) {}

    // 위치 ID 오름차순으로 잠금을 획득하여 데드락 발생 가능성 감소
    private LockedLocations lockLocations(
            InventoryMovement movement,
            Long organizationId
    ) {

        // 1. 출발 위치 및 도착 위치 ID 확인
        Long fromLocationId = movement.getFromLocation().getId();
        Long toLocationId = movement.getToLocation().getId();

        // 2. 동일 위치 이동 방지
        if (fromLocationId.equals(toLocationId)) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        // 3. 작은 ID와 큰 ID 구분
        Long firstId = Math.min(fromLocationId, toLocationId);
        Long secondId = Math.max(fromLocationId, toLocationId);

        // 4. 작은 ID부터 순차적으로 비관적 락 획득
        StorageLocation firstLocation =
                findLocationForUpdate(firstId, organizationId);

        StorageLocation secondLocation =
                findLocationForUpdate(secondId, organizationId);

        // 5. 실제 이동 방향에 맞춰 출발지와 도착지 반환
        if (fromLocationId.equals(firstId)) {
            return new LockedLocations(firstLocation, secondLocation);
        }

        return new LockedLocations(secondLocation, firstLocation);
    }

    // 잠금 획득이 완료된 출발·도착 재고
    private record LockedBalances (
            InventoryBalance fromBalance,
            Optional<InventoryBalance> toBalance
    ) {}

//    재고 ID 오름차순으로 잠금을 획득하여 데드락 발생 가능성 감소
    private LockedBalances lockBalances(
            InventoryMovement movement,
            LockedLocations locations,
            Long organizationId
    ) {
        // 1. 이동 대상 LOT 및 위치 ID 확인
        Long inventoryLotId = movement.getInventoryLot().getId();
        Long fromLocationId = locations.fromLocation().getId();
        Long toLocationId = locations.toLocation().getId();

        // 2. 기존 출발·도착 재고 ID 오름차순 조회
        List<Long> balanceIds =
                inventoryBalanceRepository.findBalanceIdsForMovement(
                        inventoryLotId,
                        List.of(fromLocationId, toLocationId),
                        organizationId
                );

        InventoryBalance fromBalance = null;
        InventoryBalance toBalance = null;

        // 3. 재고 ID 순서대로 비관적 락 획득
        for (Long balanceId : balanceIds) {

            InventoryBalance balance = inventoryBalanceRepository
                    .findById(balanceId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            // 최신 재고 수량 및 버전 갱신
            entityManager.refresh(
                    balance,
                    LockModeType.PESSIMISTIC_WRITE
            );

            // 4. 실제 위치에 따라 출발·도착 재고 구분
            Long locationId = balance.getStorageLocation().getId();

            if (locationId.equals(fromLocationId)) {
                fromBalance = balance;
            } else if (locationId.equals(toLocationId)) {
                toBalance = balance;
            }
        }

        // 5. 기존 스냅샷에서 확인되지 않은 출발지 재고 최종 확인
        if (fromBalance == null) {
            fromBalance = inventoryBalanceRepository
                    .findForUpdateByInventoryLotIdAndStorageLocationId(
                            inventoryLotId,
                            fromLocationId
                    )
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        }

        // 6. 다른 트랜잭션에서 신규 생성한 도착지 재고 확인
        if (toBalance == null) {
            toBalance = inventoryBalanceRepository
                    .findForUpdateByInventoryLotIdAndStorageLocationId(
                            inventoryLotId,
                            toLocationId
                    )
                    .orElse(null);
        }

        // 7. 출발·도착 재고 반환
        return new LockedBalances(
                fromBalance,
                Optional.ofNullable(toBalance)
        );

    }

    // 보관 위치 사용량 변경
    private void changeUsedCapacity(
            StorageLocation location,
            int quantityDelta
    ) {

        // 1. DB에서 사용량 검증 및 증감 동시 처리
        int updated = storageLocalRepository.updateUsedCapacity(
                location.getId(),
                location.getWarehouse().getId(),
                quantityDelta,
                InventoryStatus.ACTIVE
        );

        // 2. 사용량 변경 실패 시 전체 롤백
        if (updated != 1) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "보관 위치 사용량을 변경할 수 없습니다."
            );
        }

        // 3. 직접 UPDATE한 DB 값과 영속성 컨텍스트 동기화
        entityManager.refresh(
                location,
                LockModeType.PESSIMISTIC_WRITE
        );
    }

    // 실제 재고 수량 및 보관 위치 사용량 변경
    private InventoryBalance moveInventory(
            InventoryMovement movement,
            LockedLocations locations,
            LockedBalances balances
    ) {

        // 1. 이동 수량 확인
        int quantity = movement.getQuantity();

        // 2. 출발지 및 도착지 위치 확인
        StorageLocation fromLocation = locations.fromLocation();
        StorageLocation toLocation = locations.toLocation();

        // 3. 출발지 재고 확인
        InventoryBalance fromBalance = balances.fromBalance();

        // 4. 도착지 재고가 없으면 신규 생성
        InventoryBalance toBalance = balances.toBalance()
                .orElseGet(() -> InventoryBalance.builder()
                        .inventoryLot(movement.getInventoryLot())
                        .storageLocation(toLocation)
                        .build()
                );

        // 5. 출발지 사용 용량 감소
        changeUsedCapacity(fromLocation, -quantity);

        // 6. 도착지 사용 용량 증가
        changeUsedCapacity(toLocation, quantity);

        // 7. 출발지 가용재고 감소
        fromBalance.decreaseAvailable(quantity);

        // 8. 도착지 가용재고 증가
        toBalance.increaseAvailable(quantity);

        // 9. 신규 재고인 경우 저장
        if (toBalance.getId() == null) {
            toBalance = inventoryBalanceRepository.save(toBalance);
        }

        return toBalance;
    }

    // 재고 이동 거래 이력 저장
    private void saveMovementTransactions(
            InventoryMovement movement,
            InventoryBalance fromBalance,
            InventoryBalance toBalance,
            User completedBy
    ) {
        // 1. 출발지 재고 감소 이력 생성
        InventoryTransaction moveOut =
                InventoryTransaction.moveOut(
                        fromBalance,
                        movement.getQuantity(),
                        movement.getId(),
                        completedBy
                );

        // 2. 도착지 재고 증가 이력 생성
        InventoryTransaction moveIn =
                InventoryTransaction.moveIn(
                        toBalance,
                        movement.getQuantity(),
                        movement.getId(),
                        completedBy
                );

        // 3. 거래 이력 일괄 저장
        inventoryTransactionRepository.saveAll(
                List.of(moveOut, moveIn)
        );
    }
}
