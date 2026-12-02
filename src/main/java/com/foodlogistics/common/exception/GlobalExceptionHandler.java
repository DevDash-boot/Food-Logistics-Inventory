package com.foodlogistics.common.exception;

import com.foodlogistics.common.response.ErrorResponse;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // ErrorCode별 - 업무 예외. 던질 때 고른 ErrorCode의 상태 코드로, 넘긴 문구(없으면 기본 문구)로 응답한다
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> exApi(ApiException e) {
        return ErrorResponse.fail(e.getErrorCode(), e.getMessage());
    }

    // 400 - 요청 본문(@Valid) 검증 실패, 필드별 오류를 errors에 담는다
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> exValidation(MethodArgumentNotValidException e) {
        List<ErrorResponse.FieldErrorDetail> errors = e.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(fieldError -> new ErrorResponse.FieldErrorDetail(fieldError.getField(), fieldError.getDefaultMessage()))
                .toList();
        return ErrorResponse.fail(ErrorCode.VALIDATION_FAILED, errors);
    }

    // 400 - 컨트롤러 파라미터(@RequestParam·@PathVariable) 검증 실패
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponse> exHandlerValidation(HandlerMethodValidationException e) {
        List<ErrorResponse.FieldErrorDetail> errors = e.getParameterValidationResults()
                .stream()
                .flatMap(result -> result.getResolvableErrors()
                        .stream()
                        .map(error -> new ErrorResponse.FieldErrorDetail(
                                result.getMethodParameter().getParameterName(),
                                error.getDefaultMessage())))
                .toList();
        return ErrorResponse.fail(ErrorCode.VALIDATION_FAILED, errors);
    }

    // 400 - 서비스 등 컨트롤러 밖의 Bean Validation 제약 위반
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> exConstraint(ConstraintViolationException e) {
        List<ErrorResponse.FieldErrorDetail> errors = e.getConstraintViolations()
                .stream()
                .map(violation -> new ErrorResponse.FieldErrorDetail(
                        violation.getPropertyPath().toString(),
                        violation.getMessage()))
                .toList();
        return ErrorResponse.fail(ErrorCode.VALIDATION_FAILED, errors);
    }

    // 400 - 요청 본문 JSON 파싱 실패 또는 필드 타입 불일치
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> exNotReadable(HttpMessageNotReadableException e) {
        return ErrorResponse.fail(ErrorCode.INVALID_REQUEST);
    }

    // 400 - 경로·쿼리 파라미터 타입 불일치
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> exTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ErrorResponse.fail(ErrorCode.INVALID_REQUEST);
    }

    // 400 - 필수 쿼리 파라미터 누락
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> exMissingServlet(MissingServletRequestParameterException e) {
        return ErrorResponse.fail(ErrorCode.INVALID_REQUEST);
    }

    // 400 - 지원하지 않는 요청 본문 형식 (Content-Type)
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> exTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return ErrorResponse.fail(ErrorCode.INVALID_REQUEST);
    }

    // 401 - 로그인하지 않았거나 세션 만료
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ErrorResponse> exAuthentication(AuthenticationException e) {
        return ErrorResponse.fail(ErrorCode.UNAUTHORIZED);
    }

    // 403 - 역할 권한 없음 (메서드 보안에서 던져진 경우)
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> exAccessDenied(AccessDeniedException e) {
        return ErrorResponse.fail(ErrorCode.FORBIDDEN);
    }

    // 404 - 존재하지 않는 경로
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> exNoResourceFound(NoResourceFoundException e) {
        return ErrorResponse.fail(ErrorCode.NOT_FOUND);
    }

    // 405 - 지원하지 않는 HTTP 메서드
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> exMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return ErrorResponse.fail(ErrorCode.METHOD_NOT_ALLOWED);
    }

    // 409 - 낙관적 락 충돌 (동시에 같은 데이터를 수정)
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> exOptimisticLockingFailure(OptimisticLockingFailureException e) {
        return ErrorResponse.fail(ErrorCode.CONFLICT);
    }

    // 409 - 비관적 락 획득 실패 (타임아웃·데드락)
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> exPessimisticLockingFailure(PessimisticLockingFailureException e) {
        return ErrorResponse.fail(ErrorCode.CONFLICT);
    }

    // 409 - 유니크 키 등 DB 무결성 제약 위반
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> exDataIntegrityViolation(DataIntegrityViolationException e) {
        return ErrorResponse.fail(ErrorCode.CONFLICT);
    }

    // 500 - 위에서 처리하지 못한 모든 예외. 상세 원인은 로그에만 남긴다
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> exInternalServer(Exception e) {
        log.error("서버 내부 오류", e);
        return ErrorResponse.fail(ErrorCode.INTERNAL_SERVER_ERROR);
    }
}
