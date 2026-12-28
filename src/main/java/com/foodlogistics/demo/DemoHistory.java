package com.foodlogistics.demo;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/// 시연 데이터의 지난 날짜 기록
@Component
@Profile("local")
@ConditionalOnProperty(name = "app.demo-data.enabled", havingValue = "true")
@RequiredArgsConstructor
class DemoHistory {

    // 테이블별 등록 시각 열
    private record TimeTable(String name, String... columns) {
    }

    private static final List<TimeTable> TABLES = List.of(
            new TimeTable("audit_log_tb", "created_at"),
            new TimeTable("inbound_order_tb", "created_at"),
            new TimeTable("receiving_inspection_tb", "inspected_at"),
            new TimeTable("putaway_task_tb", "created_at", "started_at", "completed_at"),
            new TimeTable("putaway_line_tb", "created_at"),
            new TimeTable("inventory_transaction_tb", "created_at"),
            new TimeTable("allocation_tb", "created_at"),
            new TimeTable("shipping_inspection_tb", "inspected_at"),
            new TimeTable("return_inspection_tb", "inspected_at"),
            new TimeTable("return_processing_request_tb", "created_at"),
            new TimeTable("disposal_record_tb", "approved_at"),
            new TimeTable("quality_hold_tb", "created_at"),
            new TimeTable("inventory_movement_tb", "requested_at", "started_at", "completed_at", "cancelled_at"),
            new TimeTable("stocktake_tb", "started_at", "completed_at"),
            new TimeTable("board_post_tb", "created_at", "updated_at"),
            new TimeTable("board_comment_tb", "created_at", "updated_at"));

    // 한 작업이 만든 행의 번호 범위
    private record Step(Object[] before, Object[] after, LocalDateTime at) {
    }

    // 이미 있던 행의 시각 변경
    private record Change(String table, String column, Long id, LocalDateTime at) {
    }

    private final EntityManager entityManager;
    private final List<Step> steps = new ArrayList<>();
    private final List<Change> changes = new ArrayList<>();

    // 작업 실행과 옮길 시각 기록, 시각이 없으면 지금 그대로
    <T> T at(LocalDateTime when, Supplier<T> action) {
        if (when == null) {
            return action.get();
        }
        Object[] before = lastIds();
        T result = action.get();
        steps.add(new Step(before, lastIds(), when));
        // 데이터가 늘어도 변경 감지가 느려지지 않게 비우는 영속성 컨텍스트
        entityManager.clear();
        return result;
    }

    void change(String table, String column, Long id, LocalDateTime when) {
        changes.add(new Change(table, column, id, when));
    }

    // 엔티티가 시각을 되돌려 쓰지 않도록 모든 작업이 끝난 뒤 한 번에 변경
    void apply() {
        entityManager.flush();
        entityManager.clear();
        for (Step step : steps) {
            for (int i = 0; i < TABLES.size(); i++) {
                long from = ((Number) step.before()[i]).longValue();
                long to = ((Number) step.after()[i]).longValue();
                if (to > from) {
                    move(TABLES.get(i), from, to, step.at());
                }
            }
        }
        for (Change change : changes) {
            entityManager.createNativeQuery("update " + change.table() + " set " + change.column()
                            + " = :at where id = :id")
                    .setParameter("at", change.at())
                    .setParameter("id", change.id())
                    .executeUpdate();
        }
        steps.clear();
        changes.clear();
    }

    // 완료 전 작업의 빈 시각은 그대로 유지
    private void move(TimeTable table, long from, long to, LocalDateTime when) {
        for (String column : table.columns()) {
            entityManager.createNativeQuery("update " + table.name() + " set " + column
                            + " = :at where id > :from and id <= :to and " + column + " is not null")
                    .setParameter("at", when)
                    .setParameter("from", from)
                    .setParameter("to", to)
                    .executeUpdate();
        }
    }

    private Object[] lastIds() {
        entityManager.flush();
        return (Object[]) entityManager.createNativeQuery(TABLES.stream()
                        .map(table -> "(select coalesce(max(id), 0) from " + table.name() + ")")
                        .collect(Collectors.joining(", ", "select ", "")))
                .getSingleResult();
    }
}
