package com.foodlogistics.inventory;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.inventory.common.InventoryAuditor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class InventoryAuditorTest {

    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final InventoryAuditor auditor = new InventoryAuditor(publisher);

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 로그인_사용자를_감사_로그에_남긴다() {
        var principal = new JwtPrincipal(7L, 3L, "stock", List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));

        auditor.record(3L, "PRODUCT_CREATED", "Product", 1L, "SKU-1");

        verify(publisher).publishEvent(new AuditLogEvent(3L, 7L, "PRODUCT_CREATED", "Product", 1L, "SKU-1"));
    }

    @Test
    void 로그인_사용자가_없으면_남기지_않는다() {
        auditor.record(3L, "PRODUCT_CREATED", "Product", 1L, "SKU-1");

        verify(publisher, never()).publishEvent(any(AuditLogEvent.class));
    }
}
