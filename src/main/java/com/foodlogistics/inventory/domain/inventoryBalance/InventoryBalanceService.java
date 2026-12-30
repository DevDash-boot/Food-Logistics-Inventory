package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.inventory.common.InventoryPagination;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryBalanceService {

    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final InventoryLotRepository inventoryLotRepository;
    private final StorageLocalRepository storageLocalRepository;
    private final Clock clock;

    public PageResponse<InventoryBalanceResponse.ListItem> getInventoryBalances(
            Long organizationId,
            int page,
            InventoryBalanceFilter status
    ) {
        return getInventoryBalances(organizationId, page, InventoryPagination.PAGE_SIZE, status);
    }

    public PageResponse<InventoryBalanceResponse.ListItem> getInventoryBalances(
            Long organizationId,
            int page,
            int size,
            InventoryBalanceFilter status
    ) {
        if (page < 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        boolean quarantinedOnly = status == InventoryBalanceFilter.QUARANTINED;

        LocalDate expiredBefore = status == InventoryBalanceFilter.EXPIRED ?
                LocalDate.now(clock) : null;

        Pageable pageable = PageRequest.of(page, size, Sort.by("id"));

        Page<InventoryBalanceResponse.ListItem> balances =
                inventoryBalanceRepository
                        .findByOrganizationId(organizationId, quarantinedOnly, expiredBefore, pageable)
                        .map(InventoryBalanceResponse.ListItem::from);

        return PageResponse.from(balances);
    }

    public InventoryBalanceResponse.LotDetail getLotDetail(
            Long organizationId,
            String lotNumber
    ) {
        List<InventoryLot> lots = inventoryLotRepository
                .findByLotNumberAndProductOrganizationId(lotNumber, organizationId);

        if (lots.isEmpty()) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

        if (lots.size() > 1) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "동일한 LOT 번호를 가진 상품이 여러 개 존재합니다."
            );
        }

        InventoryLot lot = lots.getFirst();

        List<InventoryBalance> balances = inventoryBalanceRepository
                .findAllByLotIdAndOrganizationId(lot.getId(), organizationId);

        List<InventoryBalanceResponse.LocationItem> locations =
                balances.stream()
                        .map(InventoryBalanceResponse.LocationItem::from)
                        .toList();

        long availableQuantity = balances.stream()
                .mapToLong(InventoryBalance::getAvailableQuantity)
                .sum();

        long allocatedQuantity = balances.stream()
                .mapToLong(InventoryBalance::getAllocatedQuantity)
                .sum();

        long quarantinedQuantity = balances.stream()
                .mapToLong(InventoryBalance::getQuarantinedQuantity)
                .sum();

        return InventoryBalanceResponse.LotDetail.from(
                lot,
                availableQuantity,
                allocatedQuantity,
                quarantinedQuantity,
                locations
        );
    }

    public PageResponse<InventoryBalanceResponse.ListItem> getExpiringInventory(
            Long organizationId,
            int page
    ) {
        return getExpiringInventory(organizationId, page, InventoryPagination.PAGE_SIZE);
    }

    public PageResponse<InventoryBalanceResponse.ListItem> getExpiringInventory(
            Long organizationId,
            int page,
            int size
    ) {
        if(page < 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        LocalDate today = LocalDate.now(clock);

        Pageable pageable = PageRequest.of(page, size);

        Page<InventoryBalanceResponse.ListItem> balances =
                inventoryBalanceRepository
                        .findExpiringInventory(organizationId, today, pageable)
                        .map(InventoryBalanceResponse.ListItem::from);

        return PageResponse.from(balances);
    }

    // 보관 위치별 LOT 재고 조회
    public PageResponse<InventoryBalanceResponse.LocationInventoryItem> getInventoryByLocation(
            Long organizationId,
            Long locationId,
            Long productId,
            String lotNumber,
            LocalDate expirationFrom,
            LocalDate expirationTo,
            StorageType storageType,
            int page
    ) {
        return getInventoryByLocation(organizationId, locationId, productId, lotNumber, expirationFrom, expirationTo, storageType, page, InventoryPagination.PAGE_SIZE);
    }

    public PageResponse<InventoryBalanceResponse.LocationInventoryItem> getInventoryByLocation(
            Long organizationId,
            Long locationId,
            Long productId,
            String lotNumber,
            LocalDate expirationFrom,
            LocalDate expirationTo,
            StorageType storageType,
            int page,
            int size
    ) {
//        1. 페이지 번호 검증
        if (page < 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        // 2. 유통기한 검색 범위 검증
        // 저장 위치 방식(존재하는 위치에 재고 없음, 존재하지 않는 위치, 다른 조직의 위치등)이
        // 모두 빈 목록으로 반환될 수 있기 때문
        if (expirationFrom != null && expirationTo != null
                && expirationFrom.isAfter(expirationTo)) {
            throw new ApiException(
                    ErrorCode.INVALID_REQUEST,
                    "유통기한 시작일은 종료일보다 늦을 수 없습니다."
            );
        }

        // 3. 보관 위치 조회 및 조직 검증
        StorageLocation location = storageLocalRepository
                .findByIdAndWarehouseOrganizationId(
                        locationId,
                        organizationId
                )
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 4. 삭제된 보관 위치 및 창고 조회 차단
        if (location.getStatus() == InventoryStatus.DELETED
                || location.getWarehouse().getStatus() == InventoryStatus.DELETED) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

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

        // 7. 위치별 재고 조회 및 DTO 변환
        Page<InventoryBalanceResponse.LocationInventoryItem> balances =
                inventoryBalanceRepository.findInventoryByLocation(
                        organizationId,
                        locationId,
                        productId,
                        normalizedLotNumber,
                        expirationFrom,
                        expirationTo,
                        storageType,
                        InventoryStatus.DELETED,
                        pageable
                ).map(InventoryBalanceResponse.LocationInventoryItem::from);

        // 8. 공통 페이지 응답 반환
        return PageResponse.from(balances);
    }
}
