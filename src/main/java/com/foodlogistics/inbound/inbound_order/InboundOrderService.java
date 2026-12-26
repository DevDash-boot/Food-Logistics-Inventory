package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.InventoryLot;
import com.foodlogistics.inventory.domain.InventoryLotRepository;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import com.foodlogistics.inventory.domain.supplier.SupplierRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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

    /// 입고요청 등록.
    @Transactional
    public InboundOrderRes.InboundRes createOrder(JwtPrincipal jwtPrincipal , InboundOrderReq.OrderReq orderReq){
        Long orgId = jwtPrincipal.organizationId();

        Supplier supplier = supplierRepository.findByIdAndOrganizationId(orderReq.supplierId() , orgId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (supplier.getStatus() != InventoryStatus.ACTIVE) {
            String message = supplier.getStatus() == InventoryStatus.DELETED
                    ? "삭제된 거래처입니다. 다른 거래처를 선택해 주세요."
                    : "거래가 중단된 거래처입니다. 거래처를 활성화한 뒤 다시 요청해 주세요.";
            throw new ApiException(ErrorCode.INVALID_STATE , message);
        }

        List<Long> productIds = orderReq.inboundLines().stream()
                .map(InboundOrderReq.LineReq::productId).distinct().toList();

        List<Product> products = inboundRepository.findProductsByProductIds(productIds, orgId);

        if(productIds.size() != products.size()) throw new ApiException(ErrorCode.NOT_FOUND ,
                "등록되어있지 않은 상품이 존재합니다. 신규 상품 먼저 등록해주세요");

        for (Product product : products) {
            if (product.getStatus() == InventoryStatus.ACTIVE) continue;
            String message = product.getStatus() == InventoryStatus.DELETED
                    ? "상품 코드 %s는 삭제된 상품입니다. 다른 상품을 선택해 주세요."
                    : "상품 코드 %s는 비활성 상태입니다. 상품을 활성화한 뒤 다시 요청해 주세요.";
            throw new ApiException(ErrorCode.INVALID_STATE , message.formatted(product.getSku()));
        }

        // 상품들을 map으로 변환. --> for문으로 id로 상품 하나씩 꺼낼필요없이 바로 쓰려고
        // Function.identity --> 현재 stream하고 있는 주체 자체를 넣음. 여기선 products 자체인 Product.
        Map<Long , Product> productMap = products.stream()
                .collect(Collectors.toMap(Product::getId , Function.identity()));

        InboundOrder inboundOrder = InboundOrder.builder()
                .organization(supplier.getOrganization())
                .supplier(supplier)
                .expectedDate(orderReq.expectedDate())
                .build();

        inboundRepository.save(inboundOrder);

        // inboundLine생성(map에서 바로 product 꺼내면됨)
        List<InboundLine> inboundLines =  orderReq.inboundLines().stream()
                .map(line -> InboundLine.builder()
                        .inboundOrder(inboundOrder)
                        .product(productMap.get(line.productId()))
                        .expectedQuantity(line.expectedQuantity())
                        .build()).toList();

        inboundLineRepository.saveAll(inboundLines);

        return InboundOrderRes.InboundRes.of(inboundOrder , inboundLines);
    }


    /// 입고 요청 수정. (검수 전까지만 수정 허용)
    @Transactional
    public InboundOrderRes.InboundRes update(JwtPrincipal jwtPrincipal , Long orderId , InboundOrderReq.UpdateOrderReq req){
        Long orgId = jwtPrincipal.organizationId();

        // 기존 입고서 , 기존 상세목록들.
        InboundOrder order = inboundRepository.findWithLockByIdAndOrganizationId(orderId , orgId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        List<InboundLine> inboundLines = inboundLineRepository.findWithLockByIdWithProducts(orderId);

        List<InboundOrderReq.UpdateLineReq> updateLines = req.updateLines().isEmpty() ? List.of() : req.updateLines();
        List<InboundOrderReq.LineReq> addLines = req.addLines().isEmpty() ? List.of() : req.addLines();
        List<Long> deleteLineIds = req.deleteLineIds().isEmpty() ? List.of() : req.deleteLineIds();

        if(req.supplierId() == null && req.expectedDate() == null && updateLines.isEmpty() &&
            addLines.isEmpty() && deleteLineIds.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }

        Supplier supplier = null;
        if(req.supplierId() != null) {
            supplier = supplierRepository.findForUpdateByIdAndOrganizationId(req.supplierId() , orgId)
                    .orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED));
            if(supplier.getStatus() != InventoryStatus.ACTIVE) throw new ApiException(ErrorCode.INVALID_STATE);
        }

        List<Long> inboundLineIds = inboundLines.stream().map(InboundLine::getId).toList();
        Map<Long , InboundLine> inboundLineMap = inboundLines.stream()
                .collect(Collectors.toMap(InboundLine::getId , Function.identity()));

        if(inboundLineIds.size() != inboundLines.size()) throw new ApiException(ErrorCode.VALIDATION_FAILED);

        order.update(supplier , req.expectedDate());

        Set<Long> updateIds = updateLines.stream().map(InboundOrderReq.UpdateLineReq::inboundLineId)
                .collect(Collectors.toSet());
        Set<Long> deleteIds = new HashSet<>(deleteLineIds);

        if(updateIds.size() != updateLines.size()) throw new ApiException(ErrorCode.VALIDATION_FAILED);
        if(deleteIds.size() != deleteLineIds.size()) throw new ApiException(ErrorCode.VALIDATION_FAILED);
        if(!inboundLineMap.keySet().containsAll(updateIds)) throw new ApiException(ErrorCode.VALIDATION_FAILED);
        if(Collections.disjoint(updateIds , deleteIds)) throw new ApiException(ErrorCode.VALIDATION_FAILED);
        if(inboundLineIds.size() - (deleteLineIds.size() + addLines.size()) < 1) throw new ApiException(ErrorCode.VALIDATION_FAILED);

        /// 상품추가 , 상품삭제 , 상품수정 , 상품수량수정 모두 일부 , 전체 가능. (삭제는 따로)
        /// LineReq(상품Id , 예정수량)  UpdateLineReq(상세항목 , 상품Id , 예정수량)
        // 바꾸려는 상품
        List<Long> productIds =  Stream.concat(updateLines.stream().map(InboundOrderReq.UpdateLineReq::productId) ,
                addLines.stream().map(InboundOrderReq.LineReq::productId))
                .filter(Objects::nonNull).distinct().toList();

        List<Product> products = productIds.isEmpty() ? null : inboundRepository.findProductsByProductIds(productIds , orgId);

        Map<Long , Product> productMap = products.stream().collect(Collectors.toMap(Product::getId , Function.identity()));

        if(productIds.size() != products.size()) throw new ApiException(ErrorCode.VALIDATION_FAILED);

        for(Product p : products) {
            if(p.getStatus() != InventoryStatus.ACTIVE) continue;
            String msg = p.getStatus() == InventoryStatus.DELETED ?
                    "삭제" : "비활성화";
            throw new ApiException(ErrorCode.VALIDATION_FAILED, msg.formatted(p.getSku()));
        }

        for(InboundOrderReq.UpdateLineReq line : updateLines) {
            if(line.productId() == null && line.expectedQuantity() == null) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED);
            }

            InboundLine inboundLine = inboundLineMap.get(line.inboundLineId());
            Product product = productMap.get(line.productId());

            inboundLine.updateProduct(product , line.expectedQuantity());
        }

        List<InboundLine> deleteLines = inboundLines.stream()
                .filter(l -> deleteIds.contains(l.getId())).toList();

        inboundLineRepository.deleteAll(deleteLines);

        List<InboundLine> newLines = addLines.stream()
                .map(l -> InboundLine.builder()
                        .inboundOrder(order)
                        .product(productMap.get(l.productId()))
                        .expectedQuantity(l.expectedQuantity())
                        .build()).toList();

        List<InboundLine> savedLines = inboundLineRepository.saveAll(newLines);

        List<InboundLine> resultLines = new ArrayList<>(savedLines);

        resultLines.removeAll(deleteLines);
        resultLines.addAll(savedLines);

        return InboundOrderRes.InboundRes.of(order , resultLines);
    }


    /// 입고 요청 취소. (검수 전까지만 수정 허용)


    /// 검수 + 확정/거절/부분 확정.
    @Transactional
    public InboundOrderRes.ReceivingInspectionRes inspection(JwtPrincipal jwtPrincipal ,
                                                             InboundOrderReq.OrderInspectionReq req , Long inboundOrderId){
        User inspector = userRepository.findById(jwtPrincipal.userId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));

        InboundOrder inboundOrder = inboundRepository.findWithLockByIdAndOrganizationId(inboundOrderId , jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // "검수 중" 상태로
        inboundOrder.startInspection();

        List<InboundLine> inboundLines = inboundLineRepository.findWithLockByIdWithProducts(inboundOrderId);

        Map<Long, InboundLine> inboundLineMap = inboundLines.stream()
                .collect(Collectors.toMap(InboundLine::getId , Function.identity()));

        Set<Long> inboundLineIds = req.inspectionLines().stream()
                .map(InboundOrderReq.InspectionReq::inboundLineId)
                .collect(Collectors.toSet());

        if(inboundLineIds.size() != req.inspectionLines().size()) throw new ApiException(ErrorCode.VALIDATION_FAILED, "검수 중복건이 있습니다");
        if(!inboundLineIds.equals(inboundLineMap.keySet())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "입고 상세항목과 검수 항목이 일치하지 않습니다");
        }

        List<ReceivingInspection> receivingInspections = req.inspectionLines().stream()
                        .map(lineReq -> {
                            InboundLine line = inboundLineMap.get(lineReq.inboundLineId());

                            InboundInspectionResult result = inspectionResult(lineReq);
                            validate(result , line , lineReq);
                            line.recordReceivedQuantity(lineReq.receivedQuantity());

                            String reason = lineReq.reason();

                            // 온도 불량인데 직원이 적은 사유가 있다면 그 사유가 , 적은게 없다면 "온도불량"으로 등록.
                            if(!checkTemperature(line.getProduct().getStorageType() , lineReq.temperature()) &&
                                    (reason == null || reason.isBlank())) reason = "온도불량";

                            return ReceivingInspection.builder()
                                    .expirationDate(lineReq.expirationDate())
                                    .reason(reason)
                                    .manufactureDate(lineReq.manufactureDate())
                                    .receivedQuantity(lineReq.receivedQuantity())
                                    .passQuantity(lineReq.passQuantity())
                                    .failQuantity(lineReq.failQuantity())
                                    .temperature(lineReq.temperature())
                                    .inspector(inspector)
                                    .line(line)
                                    .result(result)
                                    .build();
                        }).toList();

        receivingInspectionRepository.saveAll(receivingInspections);

        boolean allPassed = receivingInspections.stream()
                .allMatch(r -> r.getResult() == InboundInspectionResult.PASSED);

        boolean allFailed = receivingInspections.stream()
                .allMatch(r -> r.getResult() == InboundInspectionResult.FAILED);

        // inboundOrder 상태저장.
        if(allPassed) inboundOrder.setPassed();
        else if (allFailed) inboundOrder.setFailed();
        else  inboundOrder.setPartialPassed();

        return InboundOrderRes.ReceivingInspectionRes.of(inboundOrder , receivingInspections);
    }


    /// 검수 처리 후 합격상품 입고확정.
    @Transactional
    public InboundOrderRes.ConfirmRes confirm(JwtPrincipal jwtPrincipal , Long inboundOrderId){
        InboundOrder inboundOrder = inboundRepository.findWithLockByIdAndOrganizationId(inboundOrderId , jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        inboundOrder.setConfirm();

        List<ReceivingInspection> inspections = receivingInspectionRepository.findAllPassedInspections(inboundOrderId);

        if (inspections.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_STATE , "합격 수량이 있는 검수 기록이 없어 입고를 확정할 수 없습니다.");
        }

        List<InventoryLot> lots = inspections.stream()
                .map(i -> {
                        InventoryLot lot = InventoryLot.builder()
                        .product(i.getInboundLine().getProduct())
                        .lotNumber(generateLot(i))
                        .manufacturedDate(i.getManufactureDate().toLocalDate())
                        .expirationDate(i.getExpirationDate().toLocalDate())
                        .build();

                        i.assignLot(lot); // 생성한 LOT를 검수기록에 저장.
                        return lot;
                }).toList();

        inventoryLotRepository.saveAll(lots);

        return InboundOrderRes.ConfirmRes.of(inboundOrder , inspections);
    }


    /// 입고등록 입고목록서 조회
    public PageResponse<InboundOrderRes.InboundListRes> inboundList(JwtPrincipal jwtPrincipal , InboundStatus status ,
                                                                    Long supplierId , Pageable pageable) {
        if(pageable.getSort().isUnsorted()) { // 기본 정렬조건
            pageable = PageRequest.of(pageable.getPageNumber() , pageable.getPageSize() ,
                    Sort.by(Sort.Direction.DESC , "id"));
        }
        Page<InboundOrderRes.InboundListRes> orders =
                inboundRepository.findInboundOrders(jwtPrincipal.organizationId(), supplierId , status , pageable);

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

    // 검수 검증
    private void validate(InboundInspectionResult result , InboundLine line , InboundOrderReq.InspectionReq req){
        StorageType type = line.getProduct().getStorageType();

        if(req.passQuantity() + req.failQuantity() != req.receivedQuantity()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "합격 / 불합격 수량이 입고된 수량과 일치하지 않습니다");
        }

        if(req.expirationDate().isBefore(req.manufactureDate())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "소비기한이 제조일보다 빠를 수 없습니다");
        }

        if(req.manufactureDate().isAfter(LocalDateTime.now())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "현재날짜가 제조일보다 빠를 수 없습니다");
        }

        if(req.expirationDate().isBefore(LocalDateTime.now())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "소비기한이 현재날짜보다 빠를 수 없습니다");
        }

        if((type == StorageType.CHILLED || type == StorageType.FROZEN) && req.temperature() == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "냉장/냉동 식품은 측정온도 필수입력입니다");
        }

        if(!checkTemperature(type , req.temperature())) {
            if(req.passQuantity() > 0) throw new ApiException(ErrorCode.VALIDATION_FAILED , "허용 온도를 벗어난 식품은 합격 불가합니다");
            return;
        }

        if((result != InboundInspectionResult.PASSED) && (req.reason() == null || req.reason().isBlank())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED , "불합격 사유를 입력해주세요");
        }
    }

    // 검수 상품 온도 체크.
    private boolean checkTemperature(StorageType type , BigDecimal temperature){
        return switch (type) {
            case CHILLED -> temperature.compareTo(new BigDecimal("10")) <= 0  &&
                            temperature.compareTo(BigDecimal.ZERO) >= 0;

            case FROZEN -> temperature.compareTo(new BigDecimal("-18")) <= 0;

            default -> true;
        };
    }

    // 검수 결과 판단.
    private InboundInspectionResult inspectionResult(InboundOrderReq.InspectionReq req) {
        if(req.passQuantity() == 0) return InboundInspectionResult.FAILED;
        else if (req.failQuantity() == 0) return InboundInspectionResult.PASSED;
        else return InboundInspectionResult.PARTIAL_PASS;
    }

    // 검수 통과상품 LOT번호 생성.(예시 : LOT-20261204-1)
    private String generateLot(ReceivingInspection inspection) {
        return String.format("LOT-%s-%d" ,
                inspection.getManufactureDate().format(DateTimeFormatter.BASIC_ISO_DATE) , inspection.getId());
    }
}
