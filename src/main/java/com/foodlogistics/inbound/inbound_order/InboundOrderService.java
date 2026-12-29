package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inbound.putaway.PutawayService;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import com.foodlogistics.inventory.domain.supplier.SupplierRepository;
import com.foodlogistics.returnquality.qualityHold.QualityHoldService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InboundOrderService {
    private final InboundRepository inboundRepository;
    private final SupplierRepository supplierRepository;
    private final InboundLineRepository inboundLineRepository;
    private final UserRepository userRepository;
    private final ReceivingInspectionRepository receivingInspectionRepository;
    private final InventoryLotRepository inventoryLotRepository;
    private final QualityHoldService qualityHoldService;
    private final PutawayService putawayService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /// 입고요청 등록.
    @Transactional
    public InboundOrderRes.InboundRes createOrder(JwtPrincipal jwtPrincipal, InboundOrderReq.OrderReq orderReq) {
        Long orgId = jwtPrincipal.organizationId();

        Supplier supplier = supplierRepository.findByIdAndOrganizationId(orderReq.supplierId(), orgId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (supplier.getStatus() != InventoryStatus.ACTIVE) {
            String message = supplier.getStatus() == InventoryStatus.DELETED
                    ? "삭제된 거래처입니다. 다른 거래처를 선택해 주세요."
                    : "거래가 중단된 거래처입니다. 거래처를 활성화한 뒤 다시 요청해 주세요.";
            throw new ApiException(ErrorCode.INVALID_STATE, message);
        }

        List<Long> productIds = orderReq.inboundLines().stream()
                .map(InboundOrderReq.LineReq::productId).distinct().toList();

        List<Product> products = inboundRepository.findProductsByProductIds(productIds, orgId);

        if (productIds.size() != products.size()) throw new ApiException(ErrorCode.NOT_FOUND,
                "등록되어있지 않은 상품이 존재합니다. 신규 상품 먼저 등록해주세요");

        for (Product product : products) {
            if (product.getStatus() == InventoryStatus.ACTIVE) continue;
            String message = product.getStatus() == InventoryStatus.DELETED
                    ? "상품 코드 %s는 삭제된 상품입니다. 다른 상품을 선택해 주세요."
                    : "상품 코드 %s는 비활성 상태입니다. 상품을 활성화한 뒤 다시 요청해 주세요.";
            throw new ApiException(ErrorCode.INVALID_STATE, message.formatted(product.getSku()));
        }

        // 상품들을 map으로 변환. --> for문으로 id로 상품 하나씩 꺼낼필요없이 바로 쓰려고
        // Function.identity --> 현재 stream하고 있는 주체 자체를 넣음. 여기선 products 자체인 Product.
        Map<Long, Product> productMap = products.stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        InboundOrder inboundOrder = InboundOrder.builder()
                .organization(supplier.getOrganization())
                .supplier(supplier)
                .expectedDate(orderReq.expectedDate())
                .build();

        inboundRepository.save(inboundOrder);

        // inboundLine생성(map에서 바로 product 꺼내면됨)
        List<InboundLine> inboundLines = orderReq.inboundLines().stream()
                .map(line -> InboundLine.builder()
                        .inboundOrder(inboundOrder)
                        .product(productMap.get(line.productId()))
                        .expectedQuantity(line.expectedQuantity())
                        .build()).toList();

        inboundLineRepository.saveAll(inboundLines);

        // 입고 요청과 상세 항목 저장이 완료된 뒤 등록 이력을 남김.
        publishAudit(
                jwtPrincipal,
                "INBOUND_CREATED",
                inboundOrder.getId(),
                "입고 요청 등록"
        );

        return InboundOrderRes.InboundRes.of(inboundOrder, inboundLines);
    }


    /// 입고 요청 수정. (검수 전까지만 수정 허용)
    @Transactional
    public InboundOrderRes.InboundRes update(JwtPrincipal jwtPrincipal, Long orderId, InboundOrderReq.UpdateOrderReq req) {
        Long orgId = jwtPrincipal.organizationId();

        InboundOrder order = inboundRepository.findWithLockByIdAndOrganizationId(orderId, orgId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        order.validateForUpdate("수정");

        // 1. 빈값이어도 Req의 NotNull에서 걸리지 않으므로 여기서 검증. 요청한 값들 중 작성하지 않은(수정하지 않은) 값은 빈 배열로.
        List<InboundOrderReq.LineReq> addLines = req.addLines() == null ? List.of() : req.addLines();
        List<InboundOrderReq.UpdateLineReq> updateLines = req.updateLines() == null ? List.of() : req.updateLines();
        List<Long> deleteLineIds = req.deleteLineIds() == null ? List.of() : req.deleteLineIds();

        if (addLines.isEmpty() && req.supplierId() == null && req.expectedDate() == null &&
                updateLines.isEmpty() && deleteLineIds.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "수정할 내용을 입력해주세요");
        }

        // 2. 거래처 조회 및 활성상태 검증.
        Supplier supplier = null;
        if (req.supplierId() != null && !req.supplierId().equals(order.getSupplier().getId())) {
            supplier = supplierRepository.findForUpdateByIdAndOrganizationId(req.supplierId(), orgId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            if (supplier.getStatus() != InventoryStatus.ACTIVE) {
                throw new ApiException(ErrorCode.INVALID_STATE, "해당 거래처는 거래활성화 상태가 아닙니다");
            }
        }
        order.update(supplier, req.expectedDate());

        // 3. 기존 입고 건 조회 후 요청한 수정 및 삭제 ID들 추출과 검증.
        List<InboundLine> lines = inboundLineRepository.findWithLockByIdWithProducts(orderId);
        Map<Long, InboundLine> lineMap = lines.stream().collect(Collectors.toMap(InboundLine::getId, Function.identity()));

        Set<Long> updateIds = updateLines.stream().map(InboundOrderReq.UpdateLineReq::inboundLineId).collect(Collectors.toSet());
        Set<Long> deleteIds = new HashSet<>(deleteLineIds);

        if (updateLines.size() != updateIds.size())
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "동일한 수정항목이 있습니다. 한번에 수정해주세요");

        if (deleteIds.size() != deleteLineIds.size())
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "동일한 삭제항목이 있습니다. 한번만 삭제해주세요");

        if (!lineMap.keySet().containsAll(updateIds))
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "해당 입고건에 속하지 않은 수정상품입니다");

        if (!lineMap.keySet().containsAll(deleteIds))
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "해당 입고건에 속하지 않은 삭제상품입니다");

        // disjoint : (updateIds , deleteIds)가 서로 겹치는 id가 없다면 true , 겹치는게 있다면 false.
        if (!Collections.disjoint(updateIds, deleteIds))
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "동일한 상품을 동시에 수정과 삭제가 불가능합니다");

        if (lines.size() - deleteIds.size() + addLines.size() < 1)
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "기존의 전체 입고품목을 삭제하셨습니다. 현재 기능은 수정기능이므로 전체삭제는 불가합니다");

        // 4. 수정 및 새로 입고시킬 상품 ID 추출.
        List<Long> productIds = addLines.stream()
                .map(InboundOrderReq.LineReq::productId)
                .distinct()
                .toList();

        List<Product> products = productIds.isEmpty() ?
                List.of() : inboundRepository.findProductsByProductIds(productIds, orgId);

        if (productIds.size() != products.size()) throw new ApiException(ErrorCode.NOT_FOUND, "등록되지 않은 상품이 존재합니다");

        Map<Long, Product> productMap = products.stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        for (Product p : productMap.values()) {
            if (p.getStatus() == InventoryStatus.ACTIVE) continue;

            String msg = p.getStatus() == InventoryStatus.DELETED ?
                    "상품 코드 %s는 삭제된 상품입니다" : "상품 코드 %s는 비활성화된 상품입니다";

            throw new ApiException(ErrorCode.INVALID_STATE, msg.formatted(p.getSku()));
        }

        // 5. 기존 입고상품 수정 및 삭제.
        for (InboundOrderReq.UpdateLineReq line : updateLines) {
            InboundLine inboundLine = lineMap.get(line.inboundLineId());

            inboundLine.updateExpectedQuantity(line.expectedQuantity());
        }

        List<InboundLine> deleteLines = lines.stream()
                .filter(l -> deleteIds.contains(l.getId()))
                .toList();

        inboundLineRepository.deleteAll(deleteLines);

        // 6. 새로운 입고상품 추가.
        List<InboundLine> newLines = addLines.stream()
                .map(l -> InboundLine.builder()
                        .inboundOrder(order)
                        .product(productMap.get(l.productId()))
                        .expectedQuantity(l.expectedQuantity())
                        .build()).toList();

        List<InboundLine> savedLines = inboundLineRepository.saveAll(newLines);

        // 7. 삭제상품 제외하고 추가품목만 포함하여 반환.
        List<InboundLine> resultLines = new ArrayList<>(lines);

        resultLines.removeAll(deleteLines);
        resultLines.addAll(savedLines);

        // 입고 요청과 상세 항목 수정이 성공한 경우에만 수정 이력을 남긴다.
        publishAudit(
                jwtPrincipal,
                "INBOUND_UPDATED",
                order.getId(),
                "입고 요청 수정"
        );

        return InboundOrderRes.InboundRes.of(order, resultLines);
    }


    /// 입고건 요청 자체를 취소. (검수 전까지만 수정 허용)
    @Transactional
    public void cancel(JwtPrincipal jwtPrincipal, Long orderId) {
        InboundOrder order = inboundRepository.findWithLockByIdAndOrganizationId(orderId, jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        order.cancel();

        // 입고 취소 상태 변경이 완료된 뒤 취소 이력을 남긴다.
        publishAudit(
                jwtPrincipal,
                "INBOUND_CANCELLED",
                order.getId(),
                "입고 요청 취소"
        );
    }



    // 도착을 확인한 시점에 상태를 먼저 저장해 다른 작업자에게도 진행 상황을 표시한다.
    @Transactional
    public void startInspection(JwtPrincipal principal, Long orderId) {
        InboundOrder order = inboundRepository.findWithLockByIdAndOrganizationId(orderId, principal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        List<InboundLine> lines = inboundLineRepository.findWithLockByIdWithProducts(orderId);

        validateNotDeletedProducts(lines);
        order.startInspection();

        publishAudit(principal, "INBOUND_INSPECTION_STARTED", orderId, "상품 도착 확인 및 입고 검수 시작");
    }

    /// 검수 시작 취소. (검수 결과 저장 전까지만 허용)
    @Transactional
    public void cancelInspection(JwtPrincipal principal, Long orderId) {
        InboundOrder order = inboundRepository.findWithLockByIdAndOrganizationId(orderId, principal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        order.cancelInspection();
        publishAudit(principal, "INBOUND_INSPECTION_CANCELLED", orderId, "입고 검수 시작 취소");
    }

    /// 검수 + 확정/거절/부분 확정.
    @Transactional
    public InboundOrderRes.ReceivingInspectionRes inspection(JwtPrincipal jwtPrincipal,
                                                             InboundOrderReq.OrderInspectionReq req, Long inboundOrderId) {
        User inspector = userRepository.findById(jwtPrincipal.userId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));

        InboundOrder inboundOrder = inboundRepository.findWithLockByIdAndOrganizationId(inboundOrderId, jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        inboundOrder.requireInspecting();

        List<InboundLine> inboundLines = inboundLineRepository.findWithLockByIdWithProducts(inboundOrderId);

        validateNotDeletedProducts(inboundLines);

        Map<Long, InboundLine> inboundLineMap = inboundLines.stream()
                .collect(Collectors.toMap(InboundLine::getId, Function.identity()));

        Set<Long> inboundLineIds = req.inspectionLines().stream()
                .map(InboundOrderReq.InspectionReq::inboundLineId)
                .collect(Collectors.toSet());

        if (inboundLineIds.size() != req.inspectionLines().size())
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "검수 중복건이 있습니다");
        if (!inboundLineIds.equals(inboundLineMap.keySet())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "입고 상세항목과 검수 항목이 일치하지 않습니다");
        }

        List<ReceivingInspection> receivingInspections = new ArrayList<>();

        for (InboundOrderReq.InspectionReq lineReq : req.inspectionLines()) {
            InboundLine line = inboundLineMap.get(lineReq.inboundLineId());

            if (lineReq.lots().isEmpty()) {
                String reason = lineReq.missingReason();

                if (reason == null || reason.isBlank()) {
                    throw new ApiException(ErrorCode.VALIDATION_FAILED, "미도착 상품은 사유를 입력해야 합니다");
                }
                line.recordNotArrived(reason.strip());
                continue;
            }

            if (lineReq.missingReason() != null && !lineReq.missingReason().isBlank()) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "도착한 상품에는 미도착 사유를 입력할 수 없습니다");
            }

            validateDuplicateLots(lineReq.lots());
            long totalReceivedQuantity = 0;

            for (InboundOrderReq.LotInspectionReq lotReq : lineReq.lots()) {
                InboundInspectionResult result = inspectionResult(lotReq);

                validate(result, line, lotReq);
                String reason = resolveFailReason(line, lotReq);

                ReceivingInspection inspection = ReceivingInspection.builder()
                        .expirationDate(lotReq.expirationDate())
                        .reason(reason)
                        .manufactureDate(lotReq.manufactureDate())
                        .receivedQuantity(lotReq.receivedQuantity())
                        .passQuantity(lotReq.passQuantity())
                        .failQuantity(lotReq.failQuantity())
                        .temperature(lotReq.temperature())
                        .inspector(inspector)
                        .line(line)
                        .result(result)
                        .build();

                receivingInspections.add(inspection);
                totalReceivedQuantity += lotReq.receivedQuantity();
            }
            if (totalReceivedQuantity > Integer.MAX_VALUE) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "실제 입고 수량이 허용범위를 초과했습니다");
            }
            line.recordReceivedQuantity((int) totalReceivedQuantity);
        }

        if (receivingInspections.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "도착한 품목이 없습니다. 검수 시작을 취소해 주세요");
        }

        receivingInspectionRepository.saveAll(receivingInspections);

        // LOT번호는 PK를 사용하여 생성하므로 DB반영 후 LOT번호 생성.
        for (ReceivingInspection inspection : receivingInspections) {
            createAndAssignLot(inspection);
            if (inspection.getFailQuantity() >= 1) qualityHoldService.holdFromInbound(inspection);
        }

        // 미도착 품목을 뺀 도착 품목만의 판정
        boolean allPassed = receivingInspections.stream()
                .allMatch(r -> r.getResult() == InboundInspectionResult.PASSED);

        boolean allFailed = receivingInspections.stream()
                .allMatch(r -> r.getResult() == InboundInspectionResult.FAILED);

        // inboundOrder 상태저장.
        if (allPassed) inboundOrder.setPassed();
        else if (allFailed) inboundOrder.setFailed();
        else inboundOrder.setPartialPassed();

        // 모든 검수 항목을 저장하고 입고 상태를 확정한 뒤 검수 결과를 기록한다.
        publishAudit(
                jwtPrincipal,
                "INBOUND_INSPECTED",
                inboundOrder.getId(),
                "입고 검수 결과: " + inboundOrder.getStatus()
        );

        return InboundOrderRes.ReceivingInspectionRes.of(inboundOrder, receivingInspections);
    }


    /// 검수 처리 후 합격상품 입고확정.
    @Transactional
    public InboundOrderRes.ConfirmRes confirm(JwtPrincipal jwtPrincipal, Long inboundOrderId) {
        InboundOrder inboundOrder = inboundRepository.findWithLockByIdAndOrganizationId(inboundOrderId, jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        inboundOrder.setConfirm();

        List<ReceivingInspection> inspections = receivingInspectionRepository.findAllPassedInspections(inboundOrderId);

        if (inspections.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "합격 수량이 있는 검수 기록이 없어 입고를 확정할 수 없습니다.");
        }

        for (ReceivingInspection i : inspections) {
            if (i.getInventoryLot() == null) throw new ApiException(ErrorCode.INVALID_STATE, "LOT가 생성되지 않은 검수 기록입니다");
        }

        putawayService.createPutawayTask(inspections); // 검수 합격후 자동으로 (입고 확정 , 적치작업 생성) 까지.

        // 입고 확정과 적치 작업 생성이 성공한 경우 확정 이력을 남긴다.
        publishAudit(
                jwtPrincipal,
                "INBOUND_CONFIRMED",
                inboundOrder.getId(),
                "입고 확정 및 적치 작업 생성"
        );

        return InboundOrderRes.ConfirmRes.of(inboundOrder, inspections);
    }


    /// 입고등록 입고목록서 조회
    public PageResponse<InboundOrderRes.InboundListRes> inboundList(JwtPrincipal jwtPrincipal, InboundStatus status,
                                                                    Long supplierId, Pageable pageable) {
        if (pageable.getSort().isUnsorted()) { // 기본 정렬조건
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Direction.DESC, "id"));
        }
        Page<InboundOrderRes.InboundListRes> orders =
                inboundRepository.findInboundOrders(jwtPrincipal.organizationId(), supplierId, status, pageable);

        return PageResponse.from(orders);
    }


    /// 입고등록서 상세 조회.
    public InboundOrderRes.InboundDetailRes inboundDetailList(JwtPrincipal jwtPrincipal, Long orderId) {
        InboundOrder order = inboundRepository.findAllInboundLinesByIdAndOrgId(orderId, jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        List<InboundOrderRes.InboundLineDetailRes> lines = inboundLineRepository.findLineDetails(orderId);

        return InboundOrderRes.InboundDetailRes.of(order, lines);
    }


    /// ================================================== 편의 메서드 =============================================

    // (제조일 , 소비기한) 함께 묶어서 Lot 생성. 서로 다른 두 객체의 (제조일 , 소비기한)이 동일하다면 equals 기준으로
    // record에서는 class와 달리 동일하다고 판단. --> 중복제거가 됨. 따라서 record는 size로 비교했을때 중복 비교가 가능.
    private record LotKey(LocalDate manufactureDate, LocalDate expirationDate) {
    }

    // 포함된 상품들 중 삭제 상품이 있는지 검증.
    private void validateNotDeletedProducts(List<InboundLine> lines) {
        for (InboundLine line : lines) {
            Product product = line.getProduct();

            if (product.getStatus() == InventoryStatus.DELETED) {
                throw new ApiException(ErrorCode.INVALID_STATE ,
                        "삭제된 상품이 포함되어 검수를 진행할 수 없습니다. 상품 코드: " + product.getSku());
            }
        }
    }

    // 동일 입고라인 내부의 LOT 중복검증.
    private void validateDuplicateLots(List<InboundOrderReq.LotInspectionReq> lots) {
        Set<LotKey> lotKeys = lots.stream()
                .map(l -> new LotKey(l.manufactureDate().toLocalDate(), l.expirationDate().toLocalDate()))
                .collect(Collectors.toSet());

        if (lotKeys.size() != lots.size()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "동일한 제조일 및 소비기한의 LOT가 중복되었습니다");
        }
    }

    // 검수 검증
    private void validate(InboundInspectionResult result, InboundLine line, InboundOrderReq.LotInspectionReq req) {
        StorageType type = line.getProduct().getStorageType();

        if ((type == StorageType.CHILLED || type == StorageType.FROZEN) && req.temperature() == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "냉장/냉동 식품은 측정온도 필수입력입니다");
        }

        boolean expired = req.expirationDate().toLocalDate().isBefore(LocalDate.now(clock));
        boolean temperatureFailed = !checkTemperature(type, req.temperature());

        if (req.passQuantity() + req.failQuantity() != req.receivedQuantity()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "합격 / 불합격 수량이 입고된 수량과 일치하지 않습니다");
        }

        if (req.expirationDate().isBefore(req.manufactureDate())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "소비기한이 제조일보다 빠를 수 없습니다");
        }

        if (req.manufactureDate().isAfter(LocalDateTime.now(clock))) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "현재날짜가 제조일보다 빠를 수 없습니다");
        }

        if (expired && req.passQuantity() > 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "소비기한이 지난 상품은 합격처리 불가합니다");
        }

        if (temperatureFailed && req.passQuantity() > 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "허용 온도를 벗어난 식품은 합격 불가합니다");
        }

        if (!expired && !temperatureFailed && (result != InboundInspectionResult.PASSED) &&
                (req.reason() == null || req.reason().isBlank())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "불합격 사유를 입력해주세요");
        }
    }

    private String resolveFailReason(InboundLine line, InboundOrderReq.LotInspectionReq req) {
        boolean expired = req.expirationDate().toLocalDate().isBefore(LocalDate.now(clock));
        boolean temperatureFailed = !checkTemperature(line.getProduct().getStorageType(), req.temperature());

        if (req.reason() != null && !req.reason().isBlank()) return req.reason();
        if (expired && temperatureFailed) return "소비기한 만료 , 온도불량";
        if (expired) return "소비기한 만료";
        if (temperatureFailed) return "온도불량";

        return null;
    }

    // 검수 상품 온도 체크.
    private boolean checkTemperature(StorageType type, BigDecimal temperature) {
        return switch (type) {
            case CHILLED -> temperature.compareTo(new BigDecimal("10")) <= 0 &&
                    temperature.compareTo(BigDecimal.ZERO) >= 0;

            case FROZEN -> temperature.compareTo(new BigDecimal("-18")) <= 0;

            default -> true;
        };
    }

    // 검수 결과 판단.
    private InboundInspectionResult inspectionResult(InboundOrderReq.LotInspectionReq req) {
        if (req.passQuantity() == 0) return InboundInspectionResult.FAILED;
        else if (req.failQuantity() == 0) return InboundInspectionResult.PASSED;
        else return InboundInspectionResult.PARTIAL_PASS;
    }

    // 검수 완료상품 내부 LOT번호 생성.(예시 : LOT-20261204-1)
    private String generateLot(ReceivingInspection inspection) {
        return String.format("LOT-%s-%d",
                inspection.getManufactureDate().format(DateTimeFormatter.BASIC_ISO_DATE), inspection.getId());
    }

    // Lot 생성과 저장.
    private void createAndAssignLot(ReceivingInspection inspection) {
        InventoryLot lot = InventoryLot.builder()
                .product(inspection.getInboundLine().getProduct())
                .lotNumber(generateLot(inspection))
                .manufacturedDate(inspection.getManufactureDate().toLocalDate())
                .expirationDate(inspection.getExpirationDate().toLocalDate())
                .build();

        inventoryLotRepository.save(lot);
        inspection.assignLot(lot);
    }

    // 입고 업무의 상태 변경 내역을 공통 감사 로그 처리기로 전달.
    private void publishAudit(
            JwtPrincipal principal,
            String action,
            Long orderId,
            String summary
    ) {
        eventPublisher.publishEvent(new AuditLogEvent(
                principal.organizationId(),
                principal.userId(),
                action,
                "InboundOrder",
                orderId,
                summary
        ));
    }
}
