package com.foodlogistics.returnquality.disposal;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.returnquality.returnorder.ReturnOrder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "disposal_record_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DisposalRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_order_id", nullable = false)
    private ReturnOrder returnOrder;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false, length = 1000)
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "approver_id", nullable = false)
    private User approverId;

    @Column(name = "approved_at", nullable = false)
    private LocalDateTime approvedAt;

    private DisposalRecord(ReturnOrder returnOrder, int quantity, String reason, User approverId,
                           LocalDateTime approvedAt) {
        this.returnOrder = returnOrder;
        this.quantity = quantity;
        this.reason = reason;
        this.approverId = approverId;
        this.approvedAt = approvedAt;
    }

    public static DisposalRecord create(
            ReturnOrder returnOrder,
            int quantity,
            String reason,
            User approverId,
            LocalDateTime approvedAt
    ) {
        if (returnOrder == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "반품 정보는 필수입니다");
        }
        if (quantity <= 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "폐기 수량은 1 이상이어야 합니다");
        }
        if (reason == null || reason.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "폐기 사유는 필수입니다");
        }
        if (approverId == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "승인자는 필수입니다");
        }
        return new DisposalRecord(returnOrder, quantity, reason, approverId, approvedAt);
    }
}
