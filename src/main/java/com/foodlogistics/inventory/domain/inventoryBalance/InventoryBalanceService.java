package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.inventory.common.InventoryPagination;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryBalanceService {

    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final InventoryLotRepository inventoryLotRepository;

    public PageResponse<InventoryBalanceResponse.ListItem> getInventoryBalances(
            Long organizationId,
            int page,
            InventoryBalanceFilter status
    ) {
        if (page < 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        boolean quarantinedOnly = status == InventoryBalanceFilter.QUARANTINED;

        LocalDate expiredBefore = status == InventoryBalanceFilter.EXPIRED ?
                LocalDate.now(ZoneId.of("Asia/Seoul")) : null;

        Pageable pageable = PageRequest.of(page, InventoryPagination.PAGE_SIZE, Sort.by("id"));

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
        if(page < 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));

        Pageable pageable = PageRequest.of(page, InventoryPagination.PAGE_SIZE);

        Page<InventoryBalanceResponse.ListItem> balances =
                inventoryBalanceRepository
                        .findExpiringInventory(organizationId, today, pageable)
                        .map(InventoryBalanceResponse.ListItem::from);

        return PageResponse.from(balances);
    }
}
