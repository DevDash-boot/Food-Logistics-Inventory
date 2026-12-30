package com.foodlogistics.inventory.domain.inventoryMovement;

import org.springframework.data.domain.Pageable;
import org.springdoc.core.annotations.ParameterObject;
import com.foodlogistics.common.web.AllowedSort;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.inventoryMovement.dto.InventoryMovementRequest;
import com.foodlogistics.inventory.domain.inventoryMovement.dto.InventoryMovementResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
public class InventoryMovementController {

    private final InventoryMovementService inventoryMovementService;

    // 재고 이동 요청 등록
    @PostMapping("/api/inventory/movements")
    public ResponseEntity<ApiResponse<InventoryMovementResponse.AddMovement>> addMovement(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @Valid @RequestBody InventoryMovementRequest.AddMovement request
    ) {
        InventoryMovement movement =
                inventoryMovementService.addMovement(
                        jwtPrincipal.organizationId(),
                        jwtPrincipal.userId(),
                        request
                );

        return ApiResponse.created(
                InventoryMovementResponse.AddMovement.from(movement)
        );
    }

    // 재고 이동 시작
    @PostMapping("/api/inventory/movements/{id}/start")
    public ResponseEntity<ApiResponse<InventoryMovementResponse.MovementResult>> startMovement(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @PathVariable("id") Long movementId
    ) {
        InventoryMovement movement =
                inventoryMovementService.startMovement(
                        jwtPrincipal.organizationId(),
                        jwtPrincipal.userId(),
                        movementId
                );

        return ApiResponse.ok(
                InventoryMovementResponse.MovementResult.from(movement)
        );
    }

    // 재고 이동 수동 취소
    @PostMapping("/api/inventory/movements/{id}/cancel")
    public ResponseEntity<ApiResponse<InventoryMovementResponse.MovementResult>> cancelMovement(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @PathVariable("id") Long movementId
    ) {
        InventoryMovement movement =
                inventoryMovementService.cancelMovement(
                        jwtPrincipal.organizationId(),
                        jwtPrincipal.userId(),
                        movementId
                );

        return ApiResponse.ok(
                InventoryMovementResponse.MovementResult.from(movement)
        );
    }

    // 재고 이동 완료
    @PostMapping("/api/inventory/movements/{id}/complete")
    public ResponseEntity<ApiResponse<InventoryMovementResponse.MovementResult>> completeMovement(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @PathVariable("id") Long movementId
    ) {
        // 1. 재고 이동 완료 처리
        InventoryMovement movement =
                inventoryMovementService.completeMovement(
                        jwtPrincipal.organizationId(),
                        jwtPrincipal.userId(),
                        movementId
                );

        // 2. 자동 취소 결과에 따른 예외 응답 처리
        if (movement.getStatus() == InventoryMovementStatus.CANCELLED) {

            if (movement.getCancelReason()
                    == MovementCancelReason.INSUFFICIENT_STOCK) {
                throw new ApiException(
                        ErrorCode.INSUFFICIENT_STOCK,
                        "출발 위치의 가용재고가 부족하여 이동이 자동 취소되었습니다."
                );
            }

            if (movement.getCancelReason()
                    == MovementCancelReason.INSUFFICIENT_CAPACITY) {
                throw new ApiException(
                        ErrorCode.INVALID_STATE,
                        "도착 위치의 보관 용량이 부족하여 이동이 자동 취소되었습니다."
                );
            }

            throw new ApiException(ErrorCode.INVALID_STATE);
        }

        // 3. 정상 완료 응답
        return ApiResponse.ok(
                InventoryMovementResponse.MovementResult.from(movement)
        );
    }

    // 재고 이동 이력 조회
    @GetMapping("/api/inventory/movements")
    public ResponseEntity<ApiResponse<PageResponse<InventoryMovementResponse.HistoryItem>>> getMovementHistory(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @RequestParam(name = "requestedFrom", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate requestedFrom,
            @RequestParam(name = "requestedTo", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate requestedTo,
            @RequestParam(name = "productId", required = false) Long productId,
            @RequestParam(name = "lotNumber", required = false) String lotNumber,
            @RequestParam(name = "status", required = false) InventoryMovementStatus status,
            @RequestParam(name = "userId", required = false) Long userId,
            @ParameterObject @AllowedSort({}) Pageable pageable
    ) {
        return ApiResponse.ok(
                inventoryMovementService.getMovementHistory(
                        jwtPrincipal.organizationId(),
                        requestedFrom,
                        requestedTo,
                        productId,
                        lotNumber,
                        status,
                        userId,
                        pageable.getPageNumber(), pageable.getPageSize()
                )
        );
    }

}