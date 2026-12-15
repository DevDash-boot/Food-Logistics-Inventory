package com.foodlogistics.inventory.domain;

import org.springframework.data.jpa.repository.JpaRepository;

public interface InventoryLotRepository extends JpaRepository<InventoryLot , Long> {
}
