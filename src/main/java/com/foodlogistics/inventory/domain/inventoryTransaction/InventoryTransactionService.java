package com.foodlogistics.inventory.domain.inventoryTransaction;

import com.foodlogistics.inventory.common.InventoryPagination;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.inventoryTransaction.dto.InventoryTransactionResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryTransactionService {

    private final InventoryTransactionRepository inventoryTransactionRepository;

    public PageResponse<InventoryTransactionResponse.ListItem> getInventoryTransactions(
            Long organizationId,
            int page
    ) {
        return getInventoryTransactions(organizationId, page, InventoryPagination.PAGE_SIZE);
    }

    public PageResponse<InventoryTransactionResponse.ListItem> getInventoryTransactions(
            Long organizationId,
            int page,
            int size
    ) {
        if (page < 0) {
            throw new ApiException(ErrorCode.INVALID_REQUEST);
        }

        Pageable pageable = PageRequest.of(
                page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id")
        );

        Page<InventoryTransactionResponse.ListItem> transactions =
                inventoryTransactionRepository
                        .findByOrganizationId(organizationId, pageable)
                        .map(InventoryTransactionResponse.ListItem::from);

        return PageResponse.from(transactions);
    }
}
