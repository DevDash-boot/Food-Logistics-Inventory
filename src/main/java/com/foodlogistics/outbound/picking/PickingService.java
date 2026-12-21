package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.outbound.allocation.Allocation;
import com.foodlogistics.outbound.allocation.AllocationStockPort;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PickingService {
    private final PickingRepository pickingRepository;
    private final OutboundOrderRepository outboundOrderRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final AllocationStockPort allocationStockPort;
    private final Clock outboundClock;

    // 일자별 추이로 한 번에 조회할 수 있는 최대 일수
    private static final int MAX_DAILY_DAYS = 92;

    // 할당 결과로 피킹 작업 생성
    @Transactional
    public void createTask(OutboundOrder outboundOrder, List<Allocation> allocations) {
        PickingTask pickingTask = PickingTask.create(outboundOrder);
        allocations.forEach(pickingTask::addLine);
        pickingRepository.save(pickingTask);
    }

    // 할당 해제 전에 시작하지 않은 피킹 작업 삭제
    @Transactional
    public void removeNotStarted(OutboundOrder outboundOrder) {
        pickingRepository.findByOutboundOrderId(outboundOrder.getId()).ifPresent(task -> {
            if (task.getStatus() != PickingStatus.PENDING || outboundOrder.getStatus() == OutboundStatus.PICKING) {
                throw new ApiException(ErrorCode.INVALID_STATE, "피킹을 시작한 출고 요청은 할당을 해제할 수 없습니다.");
            }
            pickingRepository.delete(task);
        });
    }

    // 확정할 수 없게 된 검수 중 요청의 해제
    @Transactional
    public void removeCompleted(OutboundOrder outboundOrder) {
        pickingRepository.findByOutboundOrderId(outboundOrder.getId()).ifPresent(pickingRepository::delete);
    }

    // 출고 요청의 피킹 라인
    public List<PickingLine> getLines(OutboundOrder outboundOrder) {
        return pickingRepository.findByOutboundOrderId(outboundOrder.getId())
                .map(task -> List.copyOf(task.getLines()))
                .orElse(List.of());
    }

    // 응답 변환
    private PickingRes.PickingTaskDto toDto(Long organizationId, PickingTask pickingTask) {
        Set<Long> balanceIds = pickingTask.getLines().stream()
                .map(pickingLine -> pickingLine.getAllocation().getInventoryBalanceId())
                .collect(Collectors.toSet());
        Map<Long, String> locationCodes = allocationStockPort.getLocationCodes(organizationId, balanceIds);
        // 위치 코드가 같으면 LOT 유통기한이 빠른 순(FEFO), 그것도 같으면 라인 순이다. 정보가 없는 쪽은 뒤로 보낸다.
        Set<Long> lotIds = pickingTask.getLines().stream()
                .map(pickingLine -> pickingLine.getAllocation().getInventoryLotId())
                .collect(Collectors.toSet());
        Map<Long, LocalDate> expirations = allocationStockPort.getLotExpirations(organizationId, lotIds);
        Map<Long, String> lotNumbers = allocationStockPort.getLotNumbers(organizationId, lotIds);
        Comparator<PickingLine> byLocation = Comparator
                .comparing((PickingLine l) -> locationCodes.get(l.getAllocation().getInventoryBalanceId()),
                        Comparator.nullsLast(Comparator.<String>naturalOrder()))
                .thenComparing((PickingLine l) -> expirations.get(l.getAllocation().getInventoryLotId()),
                        Comparator.nullsLast(Comparator.<LocalDate>naturalOrder()))
                .thenComparing(PickingLine::getId);
        // 엔터티 컬렉션은 건드리지 않고 복사해서 정렬한다
        List<PickingLine> sortedLines = pickingTask.getLines().stream().sorted(byLocation).toList();
        return new PickingRes.PickingTaskDto(pickingTask, sortedLines, locationCodes, lotNumbers);
    }

    // 피킹 작업 목록
    public PageResponse<PickingRes.PickingTaskDto> search(Long organizationId, PickingStatus status,
                                                          Long outboundOrderId, Pageable pageable) {
        Page<PickingTask> pages = pickingRepository.search(organizationId, status, outboundOrderId, pageable);
        return PageResponse.from(pages.map(pickingTask -> toDto(organizationId, pickingTask)));
    }

    // 출고 요청 → 작업 순서로 잠그고 조회
    private PickingTask findTaskForUpdate(Long organizationId, Long taskId) {
        Long outboundOrderId = pickingRepository.findOutboundOrderId(taskId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "피킹 작업을 찾을 수 없습니다."));
        outboundOrderRepository.findForUpdate(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        return pickingRepository.findForUpdate(taskId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "피킹 작업을 찾을 수 없습니다."));
    }

    @Transactional
    public PickingRes.PickingTaskDto start(Long organizationId, Long userId, Long taskId) {
        PickingTask pickingTask = findTaskForUpdate(organizationId, taskId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));
        pickingTask.start(user, LocalDateTime.now(outboundClock));
        pickingTask.getOutboundOrder().startPicking();

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "PICKING_STARTED",
                "PickingTask",
                pickingTask.getId(),
                "피킹 시작. 출고 요청 상태: " + pickingTask.getOutboundOrder().getStatus()
        ));
        return toDto(organizationId, pickingTask);
    }

    // 피킹 작업 완료
    @Transactional
    public PickingRes.PickingTaskDto complete(Long organizationId, Long userId,
                                              Long taskId, PickingReq.CompleteDto completeDto) {
        Map<Long, PickingReq.LineDto> inputs = new HashMap<>();
        for (PickingReq.LineDto lineDto : completeDto.lines()) {
            if (inputs.put(lineDto.pickingLineId(), lineDto) != null) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "피킹 라인이 중복 입력되었습니다.");
            }
        }
        PickingTask pickingTask = findTaskForUpdate(organizationId, taskId);
        pickingTask.complete(inputs, LocalDateTime.now(outboundClock));
        pickingTask.getOutboundOrder().finishPicking();

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "PICKING_COMPLETED",
                "PickingTask",
                pickingTask.getId(),
                "피킹 완료. 출고 요청 상태: " + pickingTask.getOutboundOrder().getStatus()
        ));
        return toDto(organizationId, pickingTask);
    }

    // 작업자별 피킹 생산성
    public List<PickingRes.ProductivityDto> productivity(Long organizationId, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 시작일은 종료일보다 늦을 수 없습니다.");
        }
        LocalDateTime fromTime = from == null ? null : from.atStartOfDay();
        LocalDateTime toExclusive = to == null ? null : to.plusDays(1).atStartOfDay();
        Map<Long, List<PickingRepository.ProductivityRow>> byAssignee = pickingRepository
                .findProductivityRows(organizationId, fromTime, toExclusive).stream()
                .collect(Collectors.groupingBy(PickingRepository.ProductivityRow::assigneeId,
                        LinkedHashMap::new, Collectors.toList()));
        return byAssignee.values().stream()
                .map(rows -> {
                    long totalSeconds = rows.stream()
                            .mapToLong(r -> Duration.between(r.startedAt(), r.completedAt()).getSeconds()).sum();
                    long lineCount = rows.stream().mapToLong(PickingRepository.ProductivityRow::lineCount).sum();
                    long shortCount = rows.stream().mapToLong(PickingRepository.ProductivityRow::shortLineCount).sum();
                    return new PickingRes.ProductivityDto(rows.get(0).assigneeId(), rows.get(0).assigneeName(),
                            rows.size(), Math.round((double) totalSeconds / rows.size()),
                            lineCount == 0 ? 0.0 : (double) shortCount / lineCount);
                })
                .sorted(Comparator.comparing(PickingRes.ProductivityDto::assigneeId))
                .toList();
    }

    // 생산성 일자별 추이
    public List<PickingRes.DailyProductivityDto> dailyProductivity(Long organizationId, LocalDate from, LocalDate to,
                                                                   Long assigneeId) {
        if (from == null || to == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 시작일과 종료일은 필수입니다.");
        }
        if (from.isAfter(to)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 시작일은 종료일보다 늦을 수 없습니다.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAILY_DAYS) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 기간은 " + MAX_DAILY_DAYS + "일 이하여야 합니다.");
        }
        Map<LocalDate, List<PickingRepository.ProductivityRow>> byDate = pickingRepository
                .findProductivityRows(organizationId, from.atStartOfDay(), to.plusDays(1).atStartOfDay()).stream()
                .filter(row -> assigneeId == null || assigneeId.equals(row.assigneeId()))
                .collect(Collectors.groupingBy(row -> row.completedAt().toLocalDate()));

        List<PickingRes.DailyProductivityDto> result = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            List<PickingRepository.ProductivityRow> rows = byDate.getOrDefault(date, List.of());
            if (rows.isEmpty()) {
                result.add(new PickingRes.DailyProductivityDto(date, 0, 0, 0.0));
                continue;
            }
            long totalSeconds = rows.stream()
                    .mapToLong(r -> Duration.between(r.startedAt(), r.completedAt()).getSeconds()).sum();
            long lineCount = rows.stream().mapToLong(PickingRepository.ProductivityRow::lineCount).sum();
            long shortCount = rows.stream().mapToLong(PickingRepository.ProductivityRow::shortLineCount).sum();
            result.add(new PickingRes.DailyProductivityDto(date, rows.size(),
                    Math.round((double) totalSeconds / rows.size()),
                    lineCount == 0 ? 0.0 : (double) shortCount / lineCount));
        }
        return result;
    }

    // 오래 방치된 진행 중 작업
    public List<PickingRes.StalledTaskDto> stalledTasks(Long organizationId, int minutes) {
        if (minutes < 1) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "방치 기준은 1분 이상이어야 합니다.");
        }
        LocalDateTime now = LocalDateTime.now(outboundClock);
        return pickingRepository.findStalled(organizationId, now.minusMinutes(minutes)).stream()
                .map(task -> new PickingRes.StalledTaskDto(task.getId(), task.getOutboundOrder().getId(),
                        task.getAssignee().getId(), task.getAssignee().getName(), task.getStartedAt(),
                        Duration.between(task.getStartedAt(), now).toMinutes()))
                .toList();
    }

    // 평균 소요 시간의 factor배보다 오래 걸려 완료한 작업
    public List<PickingRes.SlowTaskDto> slowTasks(Long organizationId, LocalDate from, LocalDate to, double factor) {
        if (from == null || to == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 시작일과 종료일은 필수입니다.");
        }
        if (from.isAfter(to)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 시작일은 종료일보다 늦을 수 없습니다.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAILY_DAYS) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 기간은 " + MAX_DAILY_DAYS + "일 이하여야 합니다.");
        }
        if (!(factor > 1.0)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "지연 배수는 1.0보다 커야 합니다.");
        }
        List<PickingRepository.DurationRow> rows = pickingRepository
                .findDurationRows(organizationId, from.atStartOfDay(), to.plusDays(1).atStartOfDay());
        if (rows.isEmpty()) {
            return List.of();
        }
        long averageSeconds = Math.round(rows.stream()
                .mapToLong(row -> Duration.between(row.startedAt(), row.completedAt()).getSeconds())
                .average().orElse(0));
        return rows.stream()
                .filter(row -> Duration.between(row.startedAt(), row.completedAt()).getSeconds() > averageSeconds * factor)
                .sorted(Comparator.comparingLong(
                        (PickingRepository.DurationRow row) -> Duration.between(row.startedAt(), row.completedAt()).getSeconds())
                        .reversed().thenComparing(PickingRepository.DurationRow::taskId))
                .map(row -> new PickingRes.SlowTaskDto(row.taskId(), row.outboundOrderId(), row.assigneeId(),
                        row.assigneeName(), row.completedAt(),
                        Duration.between(row.startedAt(), row.completedAt()).getSeconds(), averageSeconds))
                .toList();
    }

    // 부족 사유별 통계
    public List<PickingRes.ShortReasonDto> shortReasons(Long organizationId, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 시작일은 종료일보다 늦을 수 없습니다.");
        }
        LocalDateTime fromTime = from == null ? null : from.atStartOfDay();
        LocalDateTime toExclusive = to == null ? null : to.plusDays(1).atStartOfDay();
        return pickingRepository.findShortReasonRows(organizationId, fromTime, toExclusive).stream()
                .map(row -> new PickingRes.ShortReasonDto(row.reason(), row.lineCount(), row.shortQuantity()))
                .toList();
    }

    // 피킹 담당자 변경
    @Transactional
    public PickingRes.PickingTaskDto reassign(Long organizationId, Long userId, Long taskId, Long newAssigneeId) {
        PickingTask pickingTask = findTaskForUpdate(organizationId, taskId);
        User newAssignee = userRepository.findById(newAssigneeId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));
        // 다른 조직 사용자는 존재 여부가 드러나지 않도록 없는 사용자와 같게 응답한다
        if (!newAssignee.getOrganization().getId().equals(organizationId)
                || newAssignee.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(ErrorCode.NOT_FOUND_USER);
        }
        Long previousAssigneeId = pickingTask.getAssignee() == null ? null : pickingTask.getAssignee().getId();
        pickingTask.reassign(newAssignee);

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "PICKING_REASSIGNED",
                "PickingTask",
                pickingTask.getId(),
                "담당자: " + previousAssigneeId + " -> " + newAssigneeId
        ));
        return toDto(organizationId, pickingTask);
    }

    // 검수 불합격: 피킹 작업과 출고 요청을 재피킹 상태로 되돌린다
    @Transactional
    public void reopen(OutboundOrder outboundOrder) {
        PickingTask task = pickingRepository.findByOutboundOrderId(outboundOrder.getId())
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "피킹 작업이 없는 출고 요청입니다."));
        task.reopen();
        outboundOrder.restartPicking();
    }
}
