package com.foodlogistics.inbound.inbound_order;

import org.springframework.data.jpa.repository.JpaRepository;

public interface InboundRepository extends JpaRepository<InboundOrder , Long> {
}
