package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.inventory.domain.Supplier;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import javax.swing.text.html.Option;

public interface InboundRepository extends JpaRepository<InboundOrder , Long> {

}
