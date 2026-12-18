package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 피킹 작업의 담당자 변경 규칙(엔터티)만 확인한다. (#9)
class PickingTaskReassignTest {

    private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, 12, 18, 9, 0);

    private PickingTask task;
    private User worker;
    private User other;

    @BeforeEach
    void setUp() {
        task = new PickingTask();
        worker = user(1L);
        other = user(2L);
        ReflectionTestUtils.setField(task, "status", PickingStatus.IN_PROGRESS);
        ReflectionTestUtils.setField(task, "assignee", worker);
        ReflectionTestUtils.setField(task, "startedAt", STARTED_AT);
    }

    @Test
    void 진행_중인_작업은_담당자를_바꾸고_시작_시각은_그대로다() {
        task.reassign(other);

        assertThat(task.getAssignee()).isSameAs(other);
        assertThat(task.getStartedAt()).isEqualTo(STARTED_AT);
        assertThat(task.getStatus()).isEqualTo(PickingStatus.IN_PROGRESS);
    }

    @Test
    void 대기_중이거나_완료된_작업은_바꿀_수_없다() {
        for (PickingStatus status : new PickingStatus[]{PickingStatus.PENDING, PickingStatus.COMPLETED}) {
            ReflectionTestUtils.setField(task, "status", status);
            assertThatThrownBy(() -> task.reassign(other))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE));
        }
        assertThat(task.getAssignee()).isSameAs(worker);
    }

    @Test
    void 새_담당자가_없으면_400이다() {
        assertThatThrownBy(() -> task.reassign(null))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    @Test
    void 현재_담당자와_같은_사용자면_400이다() {
        assertThatThrownBy(() -> task.reassign(user(1L)))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        assertThat(task.getAssignee()).isSameAs(worker);
    }

    private User user(Long id) {
        User user = new User();
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
