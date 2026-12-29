package com.foodlogistics.outbound.picking;

import com.foodlogistics.outbound.outboundOrder.OutboundPriority;
import com.foodlogistics.account.user.*;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.outbound.allocation.Allocation;
import com.foodlogistics.outbound.allocation.AllocationStockPort;
import com.foodlogistics.outbound.lotRecall.LotRecallRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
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
    private final UserRoleRepository userRoleRepository;
    private final PickingWaveRepository pickingWaveRepository;
    private final LotRecallRepository lotRecallRepository;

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
            if (task.getStatus() != PickingStatus.PENDING && task.getStatus() != PickingStatus.ON_HOLD) {
                throw new ApiException(ErrorCode.INVALID_STATE, "피킹을 시작한 출고 요청은 할당을 해제할 수 없습니다.");
            }
            // 재피킹 대기 중에는 리콜 LOT가 있을 때만 해제
            if (outboundOrder.getStatus() == OutboundStatus.PICKING
                    && !hasRecalled(outboundOrder.getOrganization().getId(), task.getLines())) {
                throw new ApiException(ErrorCode.INVALID_STATE,
                        "다시 피킹할 출고 요청은 리콜된 LOT가 있을 때만 할당을 해제할 수 있습니다.");
            }
            leaveDissolvingWave(task);
            pickingRepository.delete(task);
        });
    }

    // 확정할 수 없게 된 검수 중 요청의 해제
    @Transactional
    public void removeCompleted(OutboundOrder outboundOrder) {
        pickingRepository.findByOutboundOrderId(outboundOrder.getId()).ifPresent(task -> {
            leaveDissolvingWave(task);
            pickingRepository.delete(task);
        });
    }

    // 출고 요청의 피킹 라인
    public List<PickingLine> getLines(OutboundOrder outboundOrder) {
        return pickingRepository.findByOutboundOrderId(outboundOrder.getId())
                .map(task -> List.copyOf(task.getLines()))
                .orElse(List.of());
    }

    // 응답 변환
    PickingRes.PickingTaskDto toDto(Long organizationId, PickingTask pickingTask) {
        return toDtos(organizationId, List.of(pickingTask)).get(0);
    }

    // 재고 정보를 한 번에 조회하는 여러 작업의 응답 변환
    List<PickingRes.PickingTaskDto> toDtos(Long organizationId, List<PickingTask> tasks) {
        if (tasks.isEmpty()) {
            return List.of();
        }
        List<Allocation> allocations = tasks.stream()
                .flatMap(task -> task.getLines().stream())
                .map(PickingLine::getAllocation)
                .toList();
        Set<Long> balanceIds = allocations.stream()
                .map(Allocation::getInventoryBalanceId)
                .collect(Collectors.toSet());
        Map<Long, AllocationStockPort.StockLocation> locations =
                allocationStockPort.getLocations(organizationId, balanceIds);
        // 창고 이름과 위치 코드가 같으면 LOT 유통기한이 빠른 순(FEFO), 그것도 같으면 라인 순이다. 정보가 없는 쪽은 뒤로 보낸다.
        Set<Long> lotIds = allocations.stream()
                .map(Allocation::getInventoryLotId)
                .collect(Collectors.toSet());
        Map<Long, LocalDate> expirations = allocationStockPort.getLotExpirations(organizationId, lotIds);
        Map<Long, String> lotNumbers = allocationStockPort.getLotNumbers(organizationId, lotIds);
        Comparator<PickingLine> byLocation = Comparator
                .comparing((PickingLine l) -> locations.get(l.getAllocation().getInventoryBalanceId()),
                        Comparator.nullsLast(Comparator
                                .comparing(AllocationStockPort.StockLocation::warehouseName)
                                .thenComparing(AllocationStockPort.StockLocation::locationCode)))
                .thenComparing((PickingLine l) -> expirations.get(l.getAllocation().getInventoryLotId()),
                        Comparator.nullsLast(Comparator.<LocalDate>naturalOrder()))
                .thenComparing(PickingLine::getId);
        // 엔터티 컬렉션은 건드리지 않고 복사해서 정렬한다
        return tasks.stream()
                .map(task -> new PickingRes.PickingTaskDto(task,
                        task.getLines().stream().sorted(byLocation).toList(), locations, lotNumbers, expirations))
                .toList();
    }

    // 피킹 작업 목록
    public PageResponse<PickingRes.PickingTaskDto> search(Long organizationId, PickingStatus status,
                                                          Long outboundOrderId, OutboundPriority priority,
                                                          Pageable pageable) {
        return search(organizationId, status, outboundOrderId, priority, false, pageable);
    }

    // byNumber면 작업 번호순
    public PageResponse<PickingRes.PickingTaskDto> search(Long organizationId, PickingStatus status,
                                                          Long outboundOrderId, OutboundPriority priority,
                                                          boolean byNumber, Pageable pageable) {
        Page<PickingTask> pages = pickingRepository.search(organizationId, status, outboundOrderId, priority,
                byNumber, pageable);
        List<PickingRes.PickingTaskDto> content = toDtos(organizationId, pages.getContent());
        return PageResponse.from(new PageImpl<>(content, pages.getPageable(), pages.getTotalElements()));
    }

    // 묶음 작업의 개별 처리 차단
    private void rejectWaveTask(PickingTask task) {
        if (task.getWave() != null) {
            throw new ApiException(ErrorCode.INVALID_STATE, "묶음에 속한 작업은 묶음 단위로 처리해야 합니다.");
        }
    }

    // 작업을 묶음에서 빼고, 1건 이하로 남으면 묶음 해체
    private void leaveDissolvingWave(PickingTask task) {
        if (task.getWave() == null) {
            return;
        }
        PickingWave wave = pickingWaveRepository.findForUpdate(task.getWave().getId(),
                        task.getOutboundOrder().getOrganization().getId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "피킹 묶음을 찾을 수 없습니다."));
        task.detachWave();
        if (wave.getTasks().size() <= 1) {
            List.copyOf(wave.getTasks()).forEach(PickingTask::detachWave);
            pickingWaveRepository.delete(wave);
        }
    }

    // 묶음 전체의 담당자 변경
    private void reassignWave(Long organizationId, PickingTask changed, User newAssignee) {
        PickingWave wave = changed.getWave();
        if (wave == null) {
            return;
        }
        wave.getTasks().stream()
                .map(PickingTask::getId)
                .filter(id -> !id.equals(changed.getId()))
                .sorted()
                .forEach(id -> findTaskForUpdate(organizationId, id).reassign(newAssignee));
        wave.changeAssignee(newAssignee);
    }

    // 리콜 LOT 차단
    private void rejectRecalled(Long organizationId, List<PickingLine> lines, String message) {
        if (hasRecalled(organizationId, lines)) {
            throw new ApiException(ErrorCode.INVALID_STATE, message);
        }
    }

    // 리콜 LOT 포함 여부
    private boolean hasRecalled(Long organizationId, List<PickingLine> lines) {
        List<Long> lotIds = lotIdsOf(lines);
        return !lotIds.isEmpty() && lotRecallRepository.existsActiveIn(organizationId, lotIds);
    }

    private List<Long> lotIdsOf(List<PickingLine> lines) {
        return lines.stream()
                .map(line -> line.getAllocation().getInventoryLotId())
                .distinct()
                .toList();
    }

    // 리콜 LOT가 있는 묶음의 시작 차단, 작업과 LOT 번호 안내
    void rejectRecalledTasks(Long organizationId, List<PickingTask> tasks) {
        List<Long> lotIds = tasks.stream().flatMap(task -> lotIdsOf(task.getLines()).stream()).distinct().toList();
        if (lotIds.isEmpty()) {
            return;
        }
        Set<Long> recalledIds = lotRecallRepository.findActiveLotIds(organizationId, lotIds);
        if (recalledIds.isEmpty()) {
            return;
        }
        Map<Long, String> lotNumbers = allocationStockPort.getLotNumbers(organizationId, recalledIds);
        String recalled = tasks.stream()
                .map(task -> Map.entry(task.getId(), lotIdsOf(task.getLines()).stream()
                        .filter(recalledIds::contains)
                        .map(lotId -> lotNumbers.getOrDefault(lotId, String.valueOf(lotId)))
                        .collect(Collectors.joining(", "))))
                .filter(entry -> !entry.getValue().isEmpty())
                .map(entry -> "작업 " + entry.getKey() + "(LOT " + entry.getValue() + ")")
                .collect(Collectors.joining(", "));
        throw new ApiException(ErrorCode.INVALID_STATE,
                "리콜된 LOT가 있습니다: " + recalled + ". 묶음에서 빼고 할당을 해제한 뒤 다시 할당해 주세요.");
    }

    // 출고 요청 → 작업 순서로 잠그고 조회
    PickingTask findTaskForUpdate(Long organizationId, Long taskId) {
        Long outboundOrderId = pickingRepository.findOutboundOrderId(taskId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "피킹 작업을 찾을 수 없습니다."));
        outboundOrderRepository.findForUpdate(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        return pickingRepository.findForUpdate(taskId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "피킹 작업을 찾을 수 없습니다."));
    }

    @Transactional
    public PickingRes.PickingTaskDto start(Long organizationId, Long userId, Long taskId) {
        rejectWaveTask(findTaskForUpdate(organizationId, taskId));
        return startTask(organizationId, userId, taskId);
    }

    // 묶음 소속 검사 없는 시작
    @Transactional
    public PickingRes.PickingTaskDto startTask(Long organizationId, Long userId, Long taskId) {
        PickingTask pickingTask = findTaskForUpdate(organizationId, taskId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));
        rejectRecalled(organizationId, pickingTask.getLines(), "리콜된 LOT가 있습니다. 할당을 해제하고 다시 할당해 주세요.");
        pickingTask.start(user, LocalDateTime.now(outboundClock));
        pickingTask.getOutboundOrder().startPicking();

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "PICKING_STARTED",
                "OutboundOrder",
                pickingTask.getOutboundOrder().getId(),
                "작업 " + pickingTask.getId() + " 피킹 시작. 출고 요청 상태: " + pickingTask.getOutboundOrder().getStatus()
        ));
        return toDto(organizationId, pickingTask);
    }

    // 피킹 작업 완료
    @Transactional
    public PickingRes.PickingTaskDto complete(Long organizationId, Long userId,
                                              Long taskId, PickingReq.CompleteDto completeDto) {
        rejectWaveTask(findTaskForUpdate(organizationId, taskId));
        return completeTask(organizationId, userId, taskId, completeDto);
    }

    // 묶음 소속 검사 없는 완료
    @Transactional
    public PickingRes.PickingTaskDto completeTask(Long organizationId, Long userId,
                                                  Long taskId, PickingReq.CompleteDto completeDto) {
        Map<Long, PickingReq.LineDto> inputs = new HashMap<>();
        for (PickingReq.LineDto lineDto : completeDto.lines()) {
            if (inputs.put(lineDto.pickingLineId(), lineDto) != null) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "피킹 라인이 중복 입력되었습니다.");
            }
        }
        PickingTask pickingTask = findTaskForUpdate(organizationId, taskId);
        // 담당자 또는 조직 관리자만 완료
        User assignee = pickingTask.getAssignee();
        boolean delegated = assignee != null && !assignee.getId().equals(userId);
        if (delegated && !userRoleRepository.findRoleCodesByUserId(userId).contains(RoleCode.ORG_ADMIN)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "담당자를 변경한 뒤 완료해 주세요.");
        }
        pickingTask.complete(inputs, LocalDateTime.now(outboundClock));
        List<PickingLine> pickingLines = pickingTask.getLines().stream()
                .filter(pickingLine -> pickingLine.getQuantity() > 0).toList();
        rejectRecalled(organizationId, pickingLines, "리콜된 LOT는 담지 말고 수량 0과 사유를 입력해 주세요.");
        pickingTask.getOutboundOrder().finishPicking();

        // 대신 완료한 담당자 표시
        String delegation = delegated ? ". 담당자 " + assignee.getId() + " 대신 완료" : "";
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "PICKING_COMPLETED",
                "OutboundOrder",
                pickingTask.getOutboundOrder().getId(),
                "작업 " + pickingTask.getId() + " 피킹 완료. 출고 요청 상태: " + pickingTask.getOutboundOrder().getStatus()
                        + delegation
        ));
        return toDto(organizationId, pickingTask);
    }

    // 담당자 후보
    public List<PickingRes.AssigneeDto> assignees(Long organizationId) {
        return pickingRepository.findAssignees(organizationId);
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

    // 덜 담은 뒤 아직 실사하지 않은 재고. 재고마다 한 줄로 합치고 최근에 덜 담은 순으로 준다.
    public List<PickingRes.ShortStockDto> shortStocks(Long organizationId) {
        return pickingRepository.findUncheckedShortStocks(organizationId).stream()
                .collect(Collectors.groupingBy(PickingRepository.ShortStockRow::inventoryBalanceId,
                        LinkedHashMap::new, Collectors.toList()))
                .values().stream()
                .map(rows -> {
                    PickingRepository.ShortStockRow latest = rows.getFirst();
                    return new PickingRes.ShortStockDto(latest.inventoryBalanceId(), latest.productName(),
                            latest.lotNumber(), latest.warehouseName(), latest.locationCode(),
                            latest.availableQuantity(),
                            rows.stream().mapToLong(PickingRepository.ShortStockRow::shortQuantity).sum(),
                            rows.stream().map(PickingRepository.ShortStockRow::reason).distinct().toList(),
                            latest.pickedAt());
                })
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
        // 피킹 가능한 역할만 담당자 지정
        List<RoleCode> assigneeRoles = userRoleRepository.findRoleCodesByUserId(newAssigneeId);
        if (!assigneeRoles.contains(RoleCode.OUTBOUND_STAFF) && !assigneeRoles.contains(RoleCode.ORG_ADMIN)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "출고 직원이나 조직 관리자만 담당자로 지정할 수 있습니다.");
        }
        Long previousAssigneeId = pickingTask.getAssignee() == null ? null : pickingTask.getAssignee().getId();
        pickingTask.reassign(newAssignee);
        reassignWave(organizationId, pickingTask, newAssignee);

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "PICKING_REASSIGNED",
                "OutboundOrder",
                pickingTask.getOutboundOrder().getId(),
                "작업 " + pickingTask.getId() + " 담당자: " + previousAssigneeId + " -> " + newAssigneeId
        ));
        return toDto(organizationId, pickingTask);
    }

    // 검수 불합격: 피킹 작업과 출고 요청을 재피킹 또는 보류 상태로 되돌린다
    @Transactional
    public void reopen(OutboundOrder outboundOrder, boolean hold) {
        PickingTask task = pickingRepository.findByOutboundOrderId(outboundOrder.getId())
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "피킹 작업이 없는 출고 요청입니다."));
        if (hold) {
            task.hold();
        } else {
            task.reopen();
        }
        leaveDissolvingWave(task);
        outboundOrder.restartPicking();
    }

    // 보류 해제
    @Transactional
    public PickingRes.PickingTaskDto resume(Long organizationId, Long userId, Long taskId) {
        PickingTask task = findTaskForUpdate(organizationId, taskId);
        task.resume();
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "PICKING_RESUMED",
                "OutboundOrder",
                task.getOutboundOrder().getId(),
                "작업 " + task.getId() + " 피킹 보류 해제. 출고 요청 상태: " + task.getOutboundOrder().getStatus()
        ));
        return toDto(organizationId, task);
    }
}
