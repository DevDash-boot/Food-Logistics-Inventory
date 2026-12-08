package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.account.user.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "return_inspection_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReturnInspection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_order_id", nullable = false)
    private ReturnOrder returnOrder;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private InspectionResult result;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "inspected_by", nullable = false)
    private User inspectedBy;

    @Column(nullable = false)
    private LocalDateTime inspectedAt;

    private String note;

    public static ReturnInspection create(ReturnOrder returnOrder, InspectionResult result, User inspectedBy, LocalDateTime inspectedAt, String note) {
        if (returnOrder == null || result == null || inspectedBy == null || inspectedAt == null) {
            throw new IllegalArgumentException("반품, 검수 결과, 처리자, 검수 시각은 필수입니다");
        }

        ReturnInspection inspection = new ReturnInspection();
        inspection.returnOrder = returnOrder;
        inspection.result = result;
        inspection.inspectedBy = inspectedBy;
        inspection.inspectedAt = inspectedAt;
        inspection.note = note;
        return inspection;
    }
}