package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(
        name = "return_processing_request_tb",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_return_processing_order_key",
                columnNames = {"return_order_id", "request_key"}
        )
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReturnProcessingRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_order_id", nullable = false)
    private ReturnOrder returnOrder;

    @Column(name = "request_key", nullable = false, length = 100)
    private String requestKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_type", nullable = false, length = 20)
    private ReturnProcessingType processingType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "processed_by", nullable = false)
    private User processedBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    private ReturnProcessingRequest(
            ReturnOrder returnOrder,
            String requestKey,
            ReturnProcessingType processingType,
            User processedBy
    ) {
        this.returnOrder = returnOrder;
        this.requestKey = requestKey;
        this.processingType = processingType;
        this.processedBy = processedBy;
    }

    public static ReturnProcessingRequest create(
            ReturnOrder returnOrder,
            String requestKey,
            ReturnProcessingType processingType,
            User processedBy
    ) {
        if (returnOrder == null || requestKey == null || requestKey.isBlank()
                || requestKey.length() > 100 || processingType == null || processedBy == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "반품 처리 요청 정보가 올바르지 않습니다");
        }
        return new ReturnProcessingRequest(
                returnOrder, requestKey, processingType, processedBy);
    }
}
