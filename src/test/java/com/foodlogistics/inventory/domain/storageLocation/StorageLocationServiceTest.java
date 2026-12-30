package com.foodlogistics.inventory.domain.storageLocation;

import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.storageLocation.dto.StorageLocationRequest;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.inventory.domain.warehouse.WarehouseRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StorageLocationServiceTest {
    private final StorageLocalRepository locations = mock(StorageLocalRepository.class);
    private final WarehouseRepository warehouses = mock(WarehouseRepository.class);
    private final InventoryBalanceRepository balances = mock(InventoryBalanceRepository.class);
    private final StorageLocationService service = new StorageLocationService(mock(com.foodlogistics.inventory.common.InventoryAuditor.class), locations, warehouses, balances);

    @Test
    void deletesLocationAndPreventsReactivation() {
        Warehouse warehouse = Warehouse.builder().id(5L).build();
        StorageLocation location = StorageLocation.builder().build();
        when(warehouses.findForUpdateByIdAndOrganizationId(5L, 7L)).thenReturn(Optional.of(warehouse));
        when(locations.findForUpdateByIdAndWarehouseId(12L, 5L)).thenReturn(Optional.of(location));

        service.deleteStorageLocation(7L, 5L, 12L);

        assertEquals(InventoryStatus.DELETED, location.getStatus());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(ApiException.class,
                () -> service.updateStorageLocation(7L, 5L, 12L,
                        new StorageLocationRequest.UpdateStorageLocation(null, true))).getErrorCode());
        assertEquals(InventoryStatus.DELETED, location.getStatus());
    }

    @Test
    void listsLocationsWithDeletedStatusExcluded() {
        Warehouse warehouse = Warehouse.builder().id(5L).build();
        PageRequest page = PageRequest.of(0, 20);
        when(warehouses.findByIdAndOrganizationId(5L, 7L)).thenReturn(Optional.of(warehouse));
        when(locations.findByWarehouseIdAndStatusNot(5L, InventoryStatus.DELETED, page))
                .thenReturn(Page.empty(page));

        assertTrue(service.getStorageLocation(7L, 5L, page).content().isEmpty());
    }

    @Test
    void rejectsDeletionWhenWarehouseIsOutsideOrganization() {
        when(warehouses.findForUpdateByIdAndOrganizationId(5L, 7L)).thenReturn(Optional.empty());

        assertEquals(ErrorCode.NOT_FOUND, assertThrows(ApiException.class,
                () -> service.deleteStorageLocation(7L, 5L, 12L)).getErrorCode());
        verifyNoInteractions(locations);
    }

    @Test
    void rejectsCreationAfterLockingADeletedWarehouse() {
        Warehouse warehouse = Warehouse.builder().status(InventoryStatus.DELETED).build();
        when(warehouses.findForUpdateByIdAndOrganizationId(5L, 7L)).thenReturn(Optional.of(warehouse));
        var request = mock(StorageLocationRequest.AddStorageLocation.class);

        assertEquals(ErrorCode.NOT_FOUND, assertThrows(ApiException.class,
                () -> service.addStorageLocation(7L, 5L, request)).getErrorCode());
        verifyNoInteractions(locations);
    }
}
