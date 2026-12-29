package com.foodlogistics.inbound.putaway;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inbound.inbound_order.InboundOrder;
import com.foodlogistics.inbound.inbound_order.InboundRepository;
import com.foodlogistics.inbound.inbound_order.InboundStatus;
import com.foodlogistics.inbound.inbound_order.ReceivingInspection;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryChangeService;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PutawayService {
    private final PutawayRepository putawayRepository;
    private final PutawayLineRepository putawayLineRepository;
    private final InboundRepository inboundRepository;
    private final UserRepository userRepository;
    private final StorageLocalRepository storageLocalRepository;
    private final InventoryChangeService inventoryChangeService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /// 적치 작업 자동 생성. (입고 확정 시 함께 생성)
    @Transactional
    public void createPutawayTask(List<ReceivingInspection> inspections) {
        List<PutawayTask> tasks = inspections.stream()
                .map(PutawayTask::fromInbound).toList();

        putawayRepository.saveAll(tasks);
    }


    /// 적치 작업 시작 및 보류 작업 재개.
    @Transactional
    public void startPutaway(Long taskId , JwtPrincipal jwtPrincipal) {
        PutawayTask task = putawayRepository.findWithLockByIdAndOrgId(taskId , jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        User assignee = userRepository.findByIdAndOrganizationId(jwtPrincipal.userId() , jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));

        task.startPutaway(assignee , LocalDateTime.now(clock));

        // 적치 작업 시작 또는 보류 작업 재개를 기록한다.
        publishAudit(
                jwtPrincipal,
                "PUTAWAY_STARTED",
                task.getId(),
                "적치 작업 시작 또는 재개"
        );
    }


    /// 적치 작업 + 모든 적재수량을 적치했다면 완료처리.
    @Transactional
    public void completePutaway(Long taskId , JwtPrincipal jwtPrincipal , PutawayReq.CompletePutawayReq req) {
        Long orgId = jwtPrincipal.organizationId();

        Long orderId = putawayRepository.findInboundOrderIdByTaskId(taskId , orgId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        InboundOrder order = inboundRepository.findWithLockByIdAndOrganizationId(orderId , orgId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if(order.getStatus() != InboundStatus.PUTAWAY_PENDING) {
            throw new ApiException(ErrorCode.INVALID_STATE , "적치 대기중인 작업이 아닙니다");
        }

        List<PutawayTask> tasks = putawayRepository.findAllWithLockByInboundOrderId(orderId , orgId);

        PutawayTask task = tasks.stream()
                .filter(t -> t.getId().equals(taskId))
                .findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        User processor = userRepository.findByIdAndOrganizationId(jwtPrincipal.userId() , orgId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER , "작업자를 찾을 수 없습니다"));

        task.completePutaway(req.quantity() , req.remainingQuantity() , LocalDateTime.now(clock));

        StorageLocation location = storageLocalRepository
                .findForUpdateByIdAndWarehouseOrganizationId(req.storageLocationId() , orgId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND , "적치 가능한 공간을 찾을 수 없습니다"));

        PutawayLine putawayLine = PutawayLine.builder()
                .task(task)
                .location(location)
                .processor(processor)
                .quantity(req.quantity())
                .build();

        putawayLineRepository.save(putawayLine);
        inventoryChangeService.putaway(orgId , task.getLot().getId() , location.getId() ,
                req.quantity() , putawayLine.getId() , processor.getId());

        if(tasks.stream().allMatch(t -> t.getStatus() == PutawayStatus.COMPLETED)) {
            order.setComplete();
        }

        // 적치 수량이 재고에 반영된 뒤 작업별 적치 이력을 남긴다.
        publishAudit(
                jwtPrincipal,
                "PUTAWAY_PROCESSED",
                task.getId(),
                "적치 수량: " + req.quantity()
                        + ", 보관 위치 ID: " + location.getId()
        );
    }


    /// 적치 보류.
    @Transactional
    public void holdPutaway(Long taskId , JwtPrincipal jwtPrincipal , PutawayReq.HoldPutawayReq req){
        PutawayTask task = putawayRepository.findWithLockByIdAndOrgId(taskId , jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        User heldStaff = userRepository.findByIdAndOrganizationId(jwtPrincipal.userId() , jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER , "보류 작업자를 찾을 수 없습니다"));

        task.holdPutaway(heldStaff , req.holdReason() , LocalDateTime.now(clock));

        // 적치 작업 보류와 사유를 기록한다.
        publishAudit(
                jwtPrincipal,
                "PUTAWAY_HELD",
                task.getId(),
                "적치 보류 사유: " + req.holdReason()
        );
    }


    /// 적치 목록 조회.
    public PageResponse<PutawayRes.PutawayListRes> putawayList(JwtPrincipal jwtPrincipal , Long orderId ,
                                                               PutawayStatus status , Long productId , Pageable pageable) {
        if(pageable.getSort().isUnsorted()) {
            pageable = PageRequest.of(pageable.getPageNumber() , pageable.getPageSize() ,
                    Sort.by(Sort.Direction.DESC , "id"));
        }

        Page<PutawayRes.PutawayListRes> res = putawayRepository.findPutawayTasks(jwtPrincipal.organizationId() , status ,
                orderId , productId , pageable);

        return PageResponse.from(res);
    }


    /// 적치 목록 상세 조회.
    public PutawayRes.PutawayDetailRes putawayDetail(JwtPrincipal jwtPrincipal , Long taskId) {
        PutawayTask task = putawayRepository.findDetailByIdAndOrgId(taskId , jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND , "조회된 적치작업이 없습니다"));

        List<PutawayRes.PutawayLineDetailRes> lines = putawayLineRepository.findAllLineByIdAndOrgId(taskId , jwtPrincipal.organizationId());

        return PutawayRes.PutawayDetailRes.of(task , lines);
    }

    // 적치 감사 이벤트를 공통 감사 로그 처리기로 전달한다.
    private void publishAudit(
            JwtPrincipal principal,
            String action,
            Long taskId,
            String summary
    ) {
        eventPublisher.publishEvent(new AuditLogEvent(
                principal.organizationId(),
                principal.userId(),
                action,
                "PutawayTask",
                taskId,
                summary
        ));
    }
}
