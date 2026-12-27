package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PickingWaveService {
    private final PickingWaveRepository pickingWaveRepository;
    private final PickingRepository pickingRepository;
    private final PickingService pickingService;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock outboundClock;

    // 묶기
    @Transactional
    public PickingWaveRes.WaveDto create(Long organizationId, Long userId, PickingWaveReq.CreateDto req) {
        List<Long> taskIds = req.taskIds().stream().distinct().sorted().toList();
        if (taskIds.size() != req.taskIds().size()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "피킹 작업이 중복 선택되었습니다.");
        }
        List<PickingTask> tasks = taskIds.stream()
                .map(id -> pickingService.findTaskForUpdate(organizationId, id)).toList();
        PickingWave wave = pickingWaveRepository.save(
                PickingWave.create(tasks.get(0).getOutboundOrder().getOrganization()));
        tasks.forEach(pickingTask -> pickingTask.assignToWave(wave));
        eventPublisher.publishEvent(new AuditLogEvent(organizationId,
                userId,
                "PICKING_WAVE_CREATED",
                "PickingWave", wave.getId(),
                summaryOf(taskIds)));
        return toRes(organizationId, wave);
    }

    // 묶음 조회
    public PickingWaveRes.WaveDto search(Long organizationId, Long waveId) {
        PickingWave wave = pickingWaveRepository.findByIdAndOrganizationId(waveId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "피킹 묶음을 찾을 수 없습니다."));
        return toRes(organizationId, wave);
    }

    // 묶음 시작
    @Transactional
    public PickingWaveRes.WaveDto start(Long organizationId, Long userId, Long waveId) {
        // 잠그는 사이 묶음에서 빠진 작업 제외
        List<PickingTask> tasks = pickingRepository.findIdsByWaveId(waveId, organizationId).stream()
                .map(taskId -> pickingService.findTaskForUpdate(organizationId, taskId))
                .filter(task -> isInWave(task, waveId))
                .toList();
        pickingService.rejectRecalledTasks(organizationId, tasks);
        tasks.forEach(task -> pickingService.startTask(organizationId, userId, task.getId()));
        PickingWave wave = findWaveForUpdate(organizationId, waveId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));
        wave.start(user, LocalDateTime.now(outboundClock));
        return toRes(organizationId, wave);
    }

    // 묶음 완료
    @Transactional
    public PickingWaveRes.WaveDto complete(Long organizationId, Long userId, Long waveId,
                                           PickingWaveReq.CompleteDto req) {
        Map<Long, PickingReq.LineDto> inputs = new HashMap<>();
        for (PickingReq.LineDto lineDto : req.lines()) {
            if (inputs.put(lineDto.pickingLineId(), lineDto)!= null) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "피킹 라인이 중복입력 되었습니다.");
            }
        }
        for (Long taskId : pickingRepository.findIdsByWaveId(waveId, organizationId)) {
            PickingTask task = pickingService.findTaskForUpdate(organizationId, taskId);
            if (!isInWave(task, waveId)) {
                continue;
            }
            List<PickingReq.LineDto> lineDtoList = task.getLines().stream()
                    .map(pickingLine -> inputs.remove(pickingLine.getId()))
                    .filter(Objects::nonNull).toList();
            pickingService.completeTask(organizationId, userId, taskId, new PickingReq.CompleteDto(lineDtoList));
        }
        if (!inputs.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "묶음에 없는 피킹 라인이 있습니다.");
        }
        PickingWave wave = findWaveForUpdate(organizationId, waveId);
        wave.complete(LocalDateTime.now(outboundClock));
        return toRes(organizationId, wave);
    }

    // 묶음 빼기
    // 묶음 잠금 뒤 최신 작업 목록을 읽기 위한 격리 수준
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PickingWaveRes.WaveDto delete(Long organizationId, Long userId, Long waveId, Long taskId) {
        PickingTask task = pickingService.findTaskForUpdate(organizationId, taskId);
        PickingWave wave = findWaveForUpdate(organizationId, waveId);
        if (!isInWave(task, waveId)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "묶음에 없는 피킹 작업입니다.");
        }
        task.leaveWave();
        eventPublisher.publishEvent(new AuditLogEvent(organizationId, userId,
                "PICKING_WAVE_TASK_REMOVED", "PickingWave",
                waveId, "작업 " + taskId + " 제외"));
        if (wave.getTasks().size() <= 1) {
            List.copyOf(wave.getTasks()).forEach(PickingTask::detachWave);
            pickingWaveRepository.delete(wave);
            return null;
        }
        return toRes(organizationId, wave);
    }

    private boolean isInWave(PickingTask task, Long waveId) {
        return task.getWave() != null && task.getWave().getId().equals(waveId);
    }

    // 작업이 많으면 번호 대신 건수
    private String summaryOf(List<Long> taskIds) {
        String summary = "피킹 묶음 생성, 작업 " + taskIds;
        return summary.length() <= 255 ? summary : "피킹 묶음 생성, 작업 " + taskIds.size() + "건";
    }

    private PickingWave findWaveForUpdate(Long organizationId, Long waveId) {
        return pickingWaveRepository.findForUpdate(waveId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "피킹 묶음을 찾을 수 없습니다."));
    }

    // 작업별 라인을 위치·LOT 기준으로 합친 응답
    private PickingWaveRes.WaveDto toRes(Long organizationId, PickingWave wave) {
        List<PickingTask> sortedTasks = wave.getTasks().stream()
                .sorted(Comparator.comparing(PickingTask::getId))
                .toList();
        List<PickingRes.PickingTaskDto> tasks = pickingService.toDtos(organizationId, sortedTasks);

        Comparator<String> nullsLast = Comparator.nullsLast(Comparator.naturalOrder());
        Map<List<String>, List<PickingWaveRes.WalkItemDto>> grouped = new LinkedHashMap<>();
        Map<List<String>, LocalDate> expirations = new HashMap<>();
        tasks.stream()
                .flatMap(task -> task.lines().stream().map(line -> Map.entry(task, line)))
                .sorted(Comparator
                        .comparing((Map.Entry<PickingRes.PickingTaskDto, PickingRes.PickingLineDto> e) ->
                                e.getValue().locationCode(), nullsLast)
                        .thenComparing(e -> e.getValue().lotNumber(), nullsLast))
                .forEach(e -> {
                    PickingRes.PickingTaskDto task = e.getKey();
                    PickingRes.PickingLineDto line = e.getValue();
                    List<String> stockKey = Arrays.asList(line.locationCode(), line.lotNumber());
                    expirations.put(stockKey, line.expirationDate());
                    grouped.computeIfAbsent(stockKey, key -> new ArrayList<>())
                            .add(new PickingWaveRes.WalkItemDto(task.id(), task.outboundOrderId(), line.id(),
                                    line.allocatedQuantity(), line.quantity(), line.shortReason()));
                });

        List<PickingWaveRes.WalkLineDto> walkLines = new ArrayList<>();
        grouped.forEach((key, items) -> walkLines.add(new PickingWaveRes.WalkLineDto(
                key.get(0), key.get(1), expirations.get(key),
                items.stream().mapToInt(PickingWaveRes.WalkItemDto::allocatedQuantity).sum(),
                walkLines.size() + 1, items)));
        return new PickingWaveRes.WaveDto(wave, tasks, walkLines);
    }
}
