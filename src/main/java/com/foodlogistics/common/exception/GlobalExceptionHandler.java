package com.foodlogistics.common.exception;

import com.foodlogistics.common.response.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.util.StringUtils;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

// /api 요청은 공통 JSON 에러 응답으로, 브라우저의 화면 요청은 에러 화면(templates/error/)으로 응답한다.
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // ErrorCode별 - 업무 예외. 던질 때 고른 ErrorCode의 상태 코드로, 넘긴 문구(없으면 기본 문구)로 응답한다
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> exApi(ApiException e) {
        return respond(ErrorResponse.fail(e.getErrorCode(), e.getMessage()));
    }

    // 400 - 요청 본문(@Valid) 검증 실패, 필드별 오류를 errors에 담는다
    // 클래스 단위 검증(예: 시작일이 종료일보다 앞서야 함) 오류는 특정 필드가 없으므로 field를 null로 담는다
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> exValidation(MethodArgumentNotValidException e) {
        // 검색 조건 객체(쿼리 파라미터)의 타입 불일치는 검증 실패가 아니라 INVALID_REQUEST다.
        // 변환 실패의 기본 문구는 영어이고 내부 클래스명이 들어 있어 그대로 내보내지 않는다
        List<ErrorResponse.FieldErrorDetail> typeErrors = e.getBindingResult()
                .getFieldErrors()
                .stream()
                .filter(FieldError::isBindingFailure)
                .map(error -> new ErrorResponse.FieldErrorDetail(error.getField(), "형식이 올바르지 않습니다."))
                .toList();
        if (!typeErrors.isEmpty()) {
            return respond(ErrorResponse.fail(ErrorCode.INVALID_REQUEST, typeErrors));
        }
        List<ErrorResponse.FieldErrorDetail> errors = e.getBindingResult()
                .getAllErrors()
                .stream()
                .map(error -> new ErrorResponse.FieldErrorDetail(
                        error instanceof FieldError fieldError ? fieldError.getField() : null,
                        error.getDefaultMessage()))
                .toList();
        return respond(ErrorResponse.fail(ErrorCode.VALIDATION_FAILED, errors));
    }

    // 400 - 컨트롤러 파라미터(@RequestParam·@PathVariable) 검증 실패
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponse> exHandlerValidation(HandlerMethodValidationException e) {
        List<ErrorResponse.FieldErrorDetail> errors = e.getParameterValidationResults()
                .stream()
                .flatMap(result -> result.getResolvableErrors()
                        .stream()
                        .map(error -> new ErrorResponse.FieldErrorDetail(
                                requestParameterName(result.getMethodParameter()),
                                error.getDefaultMessage())))
                .toList();
        return respond(ErrorResponse.fail(ErrorCode.VALIDATION_FAILED, errors));
    }

    // 400 - 컨트롤러 파라미터명 추출 (@RequestParam, @PathVariable 우선)
    private static String requestParameterName(MethodParameter parameter) {
        RequestParam requestParam = parameter.getParameterAnnotation(RequestParam.class);
        if (requestParam != null) {
            String name = firstNonBlank(requestParam.name(), requestParam.value());
            if (name != null) {
                return name;
            }
        }
        PathVariable pathVariable = parameter.getParameterAnnotation(PathVariable.class);
        if (pathVariable != null) {
            String name = firstNonBlank(pathVariable.name(), pathVariable.value());
            if (name != null) {
                return name;
            }
        }
        // Spring Boot Gradle 플러그인이 -parameters로 컴파일해 보통 null이 아니지만, 없을 때를 대비한다
        String parameterName = parameter.getParameterName();
        return parameterName != null ? parameterName : "arg" + parameter.getParameterIndex();
    }

    // 파라미터명 후보 중 비어 있지 않은 첫 번째 값 반환
    private static String firstNonBlank(String first, String second) {
        if (StringUtils.hasText(first)) {
            return first;
        }
        return StringUtils.hasText(second) ? second : null;
    }

    // 400 - 서비스 등 컨트롤러 밖의 Bean Validation 제약 위반
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> exConstraint(ConstraintViolationException e) {
        List<ErrorResponse.FieldErrorDetail> errors = e.getConstraintViolations()
                .stream()
                .map(violation -> new ErrorResponse.FieldErrorDetail(
                        violationField(violation),
                        violation.getMessage()))
                .toList();
        return respond(ErrorResponse.fail(ErrorCode.VALIDATION_FAILED, errors));
    }

    // 메서드 검증의 경로(create.request.quantity)에서 메서드 이름과 파라미터 이름을 떼고
    // 요청 필드 경로(quantity)만 남긴다. 단순 파라미터 검증(find.size)은 파라미터 이름(size)을,
    // 목록 요소 검증(create.items[0].quantity)은 목록 이름부터(items[0].quantity) 남긴다.
    // 클래스 단위 검증처럼 경로가 비면 null을 쓴다.
    private static String violationField(ConstraintViolation<?> violation) {
        List<Path.Node> nodes = new ArrayList<>();
        violation.getPropertyPath().forEach(nodes::add);

        int skip = 0;
        if (!nodes.isEmpty()
                && (nodes.getFirst().getKind() == ElementKind.METHOD || nodes.getFirst().getKind() == ElementKind.CONSTRUCTOR)) {
            skip = 1;
        }
        if (nodes.size() > skip + 1
                && nodes.get(skip).getKind() == ElementKind.PARAMETER
                && !nodes.get(skip + 1).isInIterable()) {
            skip++;
        }

        String path = violation.getPropertyPath().toString();
        for (int i = 0; i < skip; i++) {
            int dot = path.indexOf('.');
            if (dot < 0) {
                break;
            }
            path = path.substring(dot + 1);
        }
        return path.isEmpty() ? null : path;
    }

    // 400 - 요청 본문 JSON 파싱 실패 또는 필드 타입 불일치
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> exNotReadable(HttpMessageNotReadableException e) {
        return respond(ErrorResponse.fail(ErrorCode.INVALID_REQUEST));
    }

    // 400 - 경로·쿼리 파라미터 타입 불일치
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> exTypeMismatch(MethodArgumentTypeMismatchException e) {
        return respond(ErrorResponse.fail(ErrorCode.INVALID_REQUEST));
    }

    // 400 - 필수 쿼리 파라미터 누락
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> exMissingServlet(MissingServletRequestParameterException e) {
        return respond(ErrorResponse.fail(ErrorCode.INVALID_REQUEST));
    }

    // 406 - 요청한 응답 형식(Accept)을 만들 수 없음. 예: Accept: application/xml
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ErrorResponse> exNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        return respond(ErrorResponse.fail(ErrorCode.NOT_ACCEPTABLE));
    }

    // 415 - 지원하지 않는 요청 본문 형식 (Content-Type)
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> exTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return respond(ErrorResponse.fail(ErrorCode.MEDIA_TYPE_NOT_SUPPORTED));
    }

    // 401 - 로그인하지 않았거나 세션 만료
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ErrorResponse> exAuthentication(AuthenticationException e) {
        return respond(ErrorResponse.fail(ErrorCode.UNAUTHORIZED));
    }

    // 401 - ID | PASSWORD 가 틀림.
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> exBadCredentials(BadCredentialsException e) {
        return respond(ErrorResponse.fail(ErrorCode.LOGIN_FAILED));
    }

    // 403 - 역할 권한 없음 (메서드 보안에서 던져진 경우)
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> exAccessDenied(AccessDeniedException e) {
        return respond(ErrorResponse.fail(ErrorCode.FORBIDDEN));
    }

    // 404 - 존재하지 않는 경로
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> exNoResourceFound(NoResourceFoundException e) {
        return respond(ErrorResponse.fail(ErrorCode.NOT_FOUND));
    }


    // 405 - 지원하지 않는 HTTP 메서드
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> exMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return respond(ErrorResponse.fail(ErrorCode.METHOD_NOT_ALLOWED));
    }

    // 409 - 낙관적 락 충돌 (동시에 같은 데이터를 수정)
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> exOptimisticLockingFailure(OptimisticLockingFailureException e) {
        return respond(ErrorResponse.fail(ErrorCode.CONFLICT));
    }

    // 409 - 비관적 락 획득 실패 (타임아웃·데드락)
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> exPessimisticLockingFailure(PessimisticLockingFailureException e) {
        return respond(ErrorResponse.fail(ErrorCode.CONFLICT));
    }

    // 409 - 유니크 키 등 DB 무결성 제약 위반. 길이 초과처럼 값 자체가 잘못된 경우는 400
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> exDataIntegrityViolation(DataIntegrityViolationException e) {
        if (isInvalidData(e)) {
            log.warn("DB에 저장할 수 없는 값: {}", e.getMostSpecificCause().getMessage());
            return respond(ErrorResponse.fail(ErrorCode.VALIDATION_FAILED));
        }
        log.warn("DB 무결성 제약 위반: {}", e.getMostSpecificCause().getMessage());
        return respond(ErrorResponse.fail(ErrorCode.CONFLICT));
    }

    // SQLState 22로 시작하는 오류(길이 초과, 숫자 범위 초과, 날짜 형식 오류)인지 본다
    private static boolean isInvalidData(DataIntegrityViolationException e) {
        return e.getMostSpecificCause() instanceof SQLException sqlException
                && sqlException.getSQLState() != null
                && sqlException.getSQLState().startsWith("22");
    }

    // 500 - 위에서 처리하지 못한 모든 예외. 상세 원인은 로그에만 남긴다
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> exInternalServer(Exception e) {
        if (e instanceof org.springframework.web.ErrorResponse springError
                && springError.getStatusCode().is4xxClientError()) {
            HttpStatusCode status = springError.getStatusCode();
            log.warn("전용 핸들러가 없는 요청 오류 {}: {}", status.value(), e.getClass().getSimpleName());
            return respond(ErrorResponse.fail(toClientErrorCode(status)));
        }
        log.error("서버 내부 오류", e);
        return respond(ErrorResponse.fail(ErrorCode.INTERNAL_SERVER_ERROR));
    }

    private static ErrorCode toClientErrorCode(HttpStatusCode status) {
        return switch (status.value()) {
            case 404 -> ErrorCode.NOT_FOUND;
            case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
            case 406 -> ErrorCode.NOT_ACCEPTABLE;
            case 415 -> ErrorCode.MEDIA_TYPE_NOT_SUPPORTED;
            default -> ErrorCode.INVALID_REQUEST;
        };
    }

    // 모든 핸들러의 응답은 여기를 거친다.
    // API 요청이면 만든 JSON 에러 응답을 그대로 돌려주고, 화면 요청이면 JSON 대신 상태 코드만 보내
    // Spring Boot 에러 처리(/error)가 templates/error/의 에러 화면을 보여 주게 한다.
    // null을 돌려주면 응답 본문을 쓰지 않고 요청 처리를 끝낸다.
    private ResponseEntity<ErrorResponse> respond(ResponseEntity<ErrorResponse> apiResponse) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                && isPageRequest(attributes.getRequest())) {
            HttpServletResponse response = attributes.getResponse();
            if (response != null && !response.isCommitted()) {
                try {
                    response.sendError(apiResponse.getStatusCode().value());
                    return null;
                } catch (IOException ioException) {
                    log.warn("에러 화면 전환 실패, JSON으로 응답한다", ioException);
                }
            }
        }
        return apiResponse;
    }

    // 화면 요청: /api 밖의 경로를 브라우저(Accept에 text/html 포함)가 요청한 경우.
    // /api 요청과 HTML을 받지 않는 요청(curl, fetch 등)은 항상 JSON 에러 응답을 받는다.
    private static boolean isPageRequest(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.equals("/api") || path.startsWith("/api/")) {
            return false;
        }
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return accept != null && accept.contains(MediaType.TEXT_HTML_VALUE);
    }
}
