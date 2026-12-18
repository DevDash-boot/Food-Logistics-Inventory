package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.allocation.Allocation;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

// 피킹 작업 엔터티 (출고 요청 1건당 1건)
@Entity
@Getter
@Table(name = "picking_task_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PickingTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outbound_order_id", nullable = false)
    private OutboundOrder outboundOrder;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PickingStatus status;

    // 작업을 시작한 사람. 시작 전에는 null
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_id")
    private User assignee;

    // 작업 시작·완료 시각. 시작·완료 전에는 null (생산성 집계에 쓴다)
    private LocalDateTime startedAt;

    private LocalDateTime completedAt;

    @OneToMany(mappedBy = "pickingTask", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PickingLine> lines = new ArrayList<>();

    private PickingTask(OutboundOrder outboundOrder) {
        this.outboundOrder = outboundOrder;
        this.status = PickingStatus.PENDING;
    }

    public static PickingTask create(OutboundOrder outboundOrder) {
        return new PickingTask(outboundOrder);
    }

    public void start(User assignee, LocalDateTime now) {
        if (this.status != PickingStatus.PENDING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "대기 중인 피킹 작업만 시작할 수 있습니다.");
        }
        this.assignee = assignee;
        this.startedAt = now;
        this.status = PickingStatus.IN_PROGRESS;
    }

    // 작업 완료
    public void complete(Map<Long, PickingReq.LineDto> inputs, LocalDateTime now) {
        if (this.status != PickingStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE, "진행 중인 피킹 작업만 완료할 수 있습니다.");
        }
        Set<Long> lineIds = lines.stream().map(PickingLine::getId).collect(Collectors.toSet());
        if (!lineIds.equals(inputs.keySet())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "작업의 모든 피킹 라인을 정확히 입력해야 합니다.");
        }
        for (PickingLine pickingLine : lines) {
            PickingReq.LineDto lineDto = inputs.get(pickingLine.getId());
            pickingLine.pick(lineDto.quantity(), lineDto.shortReason());
            pickingLine.getAllocation().markPicked();
        }
        this.completedAt = now;
        this.status = PickingStatus.COMPLETED;
    }

    // 담당자 변경
    public void reassign(User newAssignee) {
        if (this.status != PickingStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE, "진행 중인 피킹 작업만 담당자를 바꿀 수 있습니다.");
        }
        if (newAssignee == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "새 담당자는 필수입니다.");
        }
        if (this.assignee.getId().equals(newAssignee.getId())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "현재 담당자와 같은 사용자입니다.");
        }
        this.assignee = newAssignee;
    }

    // 재피킹
    public void reopen() {
        if (this.status != PickingStatus.COMPLETED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "완료된 피킹 작업만 다시 열 수 있습니다.");
        }
        for (PickingLine pickingLine : lines) {
            pickingLine.reset();
            pickingLine.getAllocation().unpick();
        }
        this.assignee = null;
        this.startedAt = null;
        this.completedAt = null;
        this.status = PickingStatus.PENDING;
    }

    // 할당 1건당 피킹 라인 1건 추가
    public void addLine(Allocation allocation) {
        lines.add(new PickingLine(this, allocation));
    }
}
