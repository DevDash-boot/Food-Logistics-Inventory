package com.foodlogistics.inventory.domain.warehouse;

import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.warehouse.dto.WarehouseRequest;
import com.foodlogistics.inventory.domain.warehouse.dto.WarehouseResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WarehouseServiceTest {
    @Mock
    private WarehouseRepository warehouseRepository;

    @Mock
    private OrganizationRepository organizationRepository;

    @InjectMocks
    private WarehouseService warehouseService;

    @Test
    void listsWarehousesForOrganizationWithPagingAndCodeSort() {
        long organizationId = 7L;
        PageRequest pageable = PageRequest.of(1, 20, Sort.by("code"));
        Warehouse warehouse = Warehouse.builder().id(42L).code("WH-021").name("Seoul").build();
        when(warehouseRepository.findAllByOrganizationId(organizationId, pageable))
                .thenReturn(new PageImpl<>(List.of(warehouse), pageable, 21));

        PageResponse<WarehouseResponse.ListItem> response =
                warehouseService.getWarehouses(organizationId, 1);

        assertEquals(List.of(new WarehouseResponse.ListItem(42L, "WH-021", "Seoul")), response.content());
        assertEquals(1, response.page());
        assertEquals(20, response.size());
        assertEquals(21L, response.totalElements());
        assertEquals(2, response.totalPages());
    }

    @Test
    void returnsEmptyPageWhenOrganizationHasNoWarehouses() {
        long organizationId = 7L;
        PageRequest pageable = PageRequest.of(0, 20, Sort.by("code"));
        when(warehouseRepository.findAllByOrganizationId(organizationId, pageable))
                .thenReturn(Page.empty(pageable));

        PageResponse<WarehouseResponse.ListItem> response =
                warehouseService.getWarehouses(organizationId, 0);

        assertTrue(response.content().isEmpty());
        assertEquals(0L, response.totalElements());
    }

    @Test
    void updatesOnlyNameWithinOrganization() {
        long organizationId = 7L;
        long warehouseId = 42L;
        Warehouse warehouse = Warehouse.builder()
                .id(warehouseId)
                .code("WH-021")
                .name("Old name")
                .build();
        when(warehouseRepository.findByIdAndOrganizationId(warehouseId, organizationId))
                .thenReturn(Optional.of(warehouse));

        WarehouseResponse.ListItem response = warehouseService.updateWarehouse(
                warehouseId, organizationId, new WarehouseRequest.UpdateWarehouse("  Seoul Center  "));

        assertEquals("Seoul Center", warehouse.getName());
        assertEquals("WH-021", warehouse.getCode());
        assertEquals(new WarehouseResponse.ListItem(warehouseId, "WH-021", "Seoul Center"), response);
    }

    @Test
    void returnsNotFoundWhenWarehouseIsOutsideOrganization() {
        long organizationId = 7L;
        long warehouseId = 42L;
        when(warehouseRepository.findByIdAndOrganizationId(warehouseId, organizationId))
                .thenReturn(Optional.empty());

        ApiException exception = assertThrows(ApiException.class, () -> warehouseService.updateWarehouse(
                warehouseId, organizationId, new WarehouseRequest.UpdateWarehouse("Seoul Center")));

        assertEquals(ErrorCode.NOT_FOUND, exception.getErrorCode());
    }
}
