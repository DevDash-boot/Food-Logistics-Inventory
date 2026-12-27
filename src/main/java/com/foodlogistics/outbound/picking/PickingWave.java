package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

// 피킹 묶음 엔티티
@Entity
@Getter
@Table(name = "picking_wave_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PickingWave {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PickingStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_id")
    private User assignee;  // 시작 전에는 null

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime startedAt;

    private LocalDateTime completedAt;

    @OneToMany(mappedBy = "wave")
    private List<PickingTask> tasks = new ArrayList<>();

    private PickingWave(Organization organization) {
        this.organization = organization;
        this.status = PickingStatus.PENDING;
    }

    public static PickingWave create(Organization organization) {
        return new PickingWave(organization);
    }

    // 묶음 시작
    public void start(User assignee, LocalDateTime now) {
        if (this.status != PickingStatus.PENDING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "대기 중인 묶음만 시작할 수 있습니다.");
        }
        this.assignee = assignee;
        this.startedAt = now;
        this.status = PickingStatus.IN_PROGRESS;
    }

    // 담당자 변경
    public void changeAssignee(User assignee) {
        this.assignee = assignee;
    }

    // 묶음 완료
    public void complete(LocalDateTime now) {
        if (this.status != PickingStatus.IN_PROGRESS) {
            throw new ApiException(ErrorCode.INVALID_STATE, "진행 중인 묶음만 완료할 수 있습니다.");
        }
        this.completedAt = now;
        this.status = PickingStatus.COMPLETED;
    }
}
