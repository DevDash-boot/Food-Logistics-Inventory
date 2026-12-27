package com.foodlogistics.common.exception;

import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Payload;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 스프링 컨텍스트 없이 테스트용 컨트롤러 + GlobalExceptionHandler만 붙여서 응답 형식을 검증한다.
class GlobalExceptionHandlerTest {

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    // ---------- 성공 ----------

    @Test
    void 성공_응답은_data_message_timestamp를_가진다() throws Exception {
        mockMvc.perform(get("/test/ok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("hello"))
                .andExpect(jsonPath("$.message").value("성공"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    // ---------- 400 ----------

    @Test
    void 본문_검증_실패는_400_VALIDATION_FAILED와_필드_오류를_반환한다() throws Exception {
        mockMvc.perform(post("/test/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].reason").value("이름은 필수입니다."));
    }

    @Test
    void 파라미터_검증_실패는_400_VALIDATION_FAILED를_반환한다() throws Exception {
        mockMvc.perform(get("/test/param").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void JSON_형식이_깨지면_400_INVALID_REQUEST를_반환한다() throws Exception {
        mockMvc.perform(post("/test/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{깨진 json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void 경로_변수_타입이_맞지_않으면_400_INVALID_REQUEST를_반환한다() throws Exception {
        mockMvc.perform(get("/test/items/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void 필수_쿼리_파라미터가_없으면_400_INVALID_REQUEST를_반환한다() throws Exception {
        mockMvc.perform(get("/test/param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void 컨트롤러_밖_제약_위반은_400_VALIDATION_FAILED와_필드_오류를_반환한다() throws Exception {
        mockMvc.perform(get("/test/constraint"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].reason").value("이름은 필수입니다."));
    }

    @Test
    void 이름을_지정한_쿼리_파라미터_검증_실패는_지정한_이름을_field로_반환한다() throws Exception {
        mockMvc.perform(get("/test/renamed-param").param("page_size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("page_size"));
    }

    @Test
    void 이름을_지정하지_않은_쿼리_파라미터_검증_실패는_파라미터_이름을_field로_반환한다() throws Exception {
        mockMvc.perform(get("/test/param").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    // ---------- 406 / 415 ----------

    @Test
    void 지원하지_않는_Content_Type은_415_MEDIA_TYPE_NOT_SUPPORTED를_반환한다() throws Exception {
        mockMvc.perform(post("/test/validate")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("name"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("MEDIA_TYPE_NOT_SUPPORTED"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    // 본문은 클라이언트가 받지 않는 JSON이라 전달되지 않을 수 있어 상태 코드만 검증한다
    @Test
    void 만들_수_없는_응답_형식을_요청하면_500이_아니라_406을_반환한다() throws Exception {
        mockMvc.perform(get("/test/ok").accept(MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable());
    }

    // ---------- 401 / 403 ----------

    @Test
    void 인증_예외는_401_UNAUTHORIZED를_반환한다() throws Exception {
        mockMvc.perform(get("/test/unauthorized"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void 아이디_또는_비밀번호가_틀리면_401_LOGIN_FAILED를_반환한다() throws Exception {
        mockMvc.perform(get("/test/bad-credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("LOGIN_FAILED"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void 권한_예외는_403_FORBIDDEN을_반환한다() throws Exception {
        mockMvc.perform(get("/test/forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    // ---------- 404 ----------

    @Test
    void 자원을_찾지_못하면_404_NOT_FOUND를_반환한다() throws Exception {
        mockMvc.perform(get("/test/no-resource"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    // ---------- 405 ----------

    @Test
    void 지원하지_않는_메서드는_405_METHOD_NOT_ALLOWED를_반환한다() throws Exception {
        mockMvc.perform(put("/test/ok"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    // ---------- 409 ----------

    @Test
    void ApiException은_ErrorCode의_상태와_코드로_응답한다() throws Exception {
        mockMvc.perform(get("/test/stock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.message").value(ErrorCode.INSUFFICIENT_STOCK.getMessage()))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void 낙관적_락_충돌은_409_CONFLICT를_반환한다() throws Exception {
        mockMvc.perform(get("/test/optimistic-lock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void 비관적_락_획득_실패는_409_CONFLICT를_반환한다() throws Exception {
        mockMvc.perform(get("/test/pessimistic-lock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void DB_무결성_제약_위반은_409_CONFLICT를_반환한다() throws Exception {
        mockMvc.perform(get("/test/integrity"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void DB에_저장할_수_없는_값은_400_VALIDATION_FAILED를_반환한다() throws Exception {
        mockMvc.perform(get("/test/too-long"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void ApiException에_직접_쓴_문구를_넘기면_응답_message에_그대로_담긴다() throws Exception {
        mockMvc.perform(get("/test/custom-message"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.message").value("LOT A-1의 가용 재고가 부족합니다. (요청 50, 가용 30)"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void ApiException의_문구가_비어_있으면_ErrorCode_기본_문구를_쓴다() throws Exception {
        mockMvc.perform(get("/test/blank-message"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(ErrorCode.INSUFFICIENT_STOCK.getMessage()));
    }

    // ---------- 전용 핸들러가 없는 Spring 표준 요청 오류 ----------

    @Test
    void 필수_헤더가_없으면_500이_아니라_400_INVALID_REQUEST를_반환한다() throws Exception {
        mockMvc.perform(get("/test/header"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void Spring이_404로_정한_예외는_404_NOT_FOUND를_반환한다() throws Exception {
        mockMvc.perform(get("/test/status/404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 대응하는_코드가_없는_4xx는_400_INVALID_REQUEST로_반환한다() throws Exception {
        mockMvc.perform(get("/test/status/413"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void Spring이_5xx로_정한_예외는_500_INTERNAL_SERVER_ERROR를_반환한다() throws Exception {
        mockMvc.perform(get("/test/status/503"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));
    }

    // ---------- 검증 오류의 field ----------

    @Test
    void 클래스_단위_검증_실패는_field가_null인_오류로_반환한다() throws Exception {
        mockMvc.perform(post("/test/period")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-12-31\",\"to\":\"2026-12-01\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.errors[0].reason").value("시작일은 종료일보다 늦을 수 없습니다."));
    }

    @Test
    void 서비스_메서드_검증의_field는_메서드와_파라미터_이름_없이_필드명만_반환한다() throws Exception {
        mockMvc.perform(get("/test/service/create"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"));
    }

    @Test
    void 서비스_메서드의_단순_파라미터_검증은_파라미터_이름을_field로_반환한다() throws Exception {
        mockMvc.perform(get("/test/service/find"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    @Test
    void 서비스_메서드의_목록_요소_검증은_목록_이름과_순번을_포함한_field를_반환한다() throws Exception {
        mockMvc.perform(get("/test/service/create-all"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].name"));
    }

    // ---------- 화면 요청 ----------

    @Test
    void 화면_요청의_오류는_JSON_대신_상태_코드만_보내_에러_화면으로_넘긴다() throws Exception {
        mockMvc.perform(get("/test/boom").accept(MediaType.TEXT_HTML))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(""));
    }

    @Test
    void 없는_화면_주소는_404_상태로_에러_화면으로_넘긴다() throws Exception {
        mockMvc.perform(get("/test/no-resource").accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    void api_경로는_브라우저가_요청해도_JSON_에러_응답을_반환한다() throws Exception {
        mockMvc.perform(get("/api/test/boom").accept(MediaType.TEXT_HTML, MediaType.APPLICATION_JSON))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));
    }

    // ---------- 500 ----------

    @Test
    void 예상하지_못한_예외는_500을_반환하고_내부_메시지를_숨긴다() throws Exception {
        mockMvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.message").value(ErrorCode.INTERNAL_SERVER_ERROR.getMessage()))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("내부 상세 메시지"))))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    // ---------- 테스트 전용 컨트롤러 ----------

    // 주의: 컨트롤러에 @Validated를 붙이면 Spring 내장 파라미터 검증이 꺼져
    // HandlerMethodValidationException이 아니라 ConstraintViolationException 경로가 된다.
    @RestController
    static class TestController {

        @GetMapping("/test/ok")
        ResponseEntity<ApiResponse<String>> ok() {
            return ApiResponse.ok("hello");
        }

        @PostMapping("/test/validate")
        ResponseEntity<ApiResponse<Void>> validate(@Valid @RequestBody TestRequest request) {
            return ApiResponse.ok();
        }

        @GetMapping("/test/param")
        ResponseEntity<ApiResponse<Integer>> param(@RequestParam @Min(1) int size) {
            return ApiResponse.ok(size);
        }

        @GetMapping("/test/renamed-param")
        ResponseEntity<ApiResponse<Integer>> renamedParam(@RequestParam("page_size") @Min(1) int pageSize) {
            return ApiResponse.ok(pageSize);
        }

        @GetMapping("/test/items/{id}")
        ResponseEntity<ApiResponse<Long>> item(@PathVariable Long id) {
            return ApiResponse.ok(id);
        }

        @GetMapping("/test/stock")
        void stock() {
            throw new ApiException(ErrorCode.INSUFFICIENT_STOCK);
        }

        @GetMapping("/test/constraint")
        void constraint() {
            Set<ConstraintViolation<TestRequest>> violations =
                    Validation.buildDefaultValidatorFactory().getValidator().validate(new TestRequest(""));
            throw new ConstraintViolationException(violations);
        }

        @GetMapping("/test/unauthorized")
        void unauthorized() {
            throw new InsufficientAuthenticationException("로그인 필요");
        }

        @GetMapping("/test/bad-credentials")
        void badCredentials() {
            throw new BadCredentialsException("아이디 또는 비밀번호 불일치");
        }

        @GetMapping("/test/forbidden")
        void forbidden() {
            throw new AccessDeniedException("권한 없음");
        }

        @GetMapping("/test/no-resource")
        void noResource() throws Exception {
            throw new NoResourceFoundException(HttpMethod.GET, "/test/no-resource", "no-resource");
        }

        @GetMapping("/test/optimistic-lock")
        void optimisticLock() {
            throw new OptimisticLockingFailureException("낙관적 락 충돌");
        }

        @GetMapping("/test/pessimistic-lock")
        void pessimisticLock() {
            throw new CannotAcquireLockException("락 획득 실패");
        }

        @GetMapping("/test/integrity")
        void integrity() {
            throw new DataIntegrityViolationException("유니크 키 중복",
                    new SQLException("Duplicate entry", "23000"));
        }

        @GetMapping("/test/too-long")
        void tooLong() {
            throw new DataIntegrityViolationException("길이 초과",
                    new SQLException("Data too long for column", "22001"));
        }

        @GetMapping("/test/custom-message")
        void customMessage() {
            throw new ApiException(ErrorCode.INSUFFICIENT_STOCK, "LOT A-1의 가용 재고가 부족합니다. (요청 50, 가용 30)");
        }

        @GetMapping("/test/blank-message")
        void blankMessage() {
            throw new ApiException(ErrorCode.INSUFFICIENT_STOCK, " ");
        }

        @GetMapping("/test/header")
        ResponseEntity<ApiResponse<String>> header(@RequestHeader("X-Request-Id") String requestId) {
            return ApiResponse.ok(requestId);
        }

        @GetMapping("/test/status/{code}")
        void status(@PathVariable int code) {
            throw new ResponseStatusException(HttpStatus.valueOf(code));
        }

        @PostMapping("/test/period")
        ResponseEntity<ApiResponse<Void>> period(@Valid @RequestBody PeriodRequest request) {
            return ApiResponse.ok();
        }

        // 서비스 계층 메서드 검증(MethodValidationPostProcessor)이 만드는 ConstraintViolationException을 재현한다
        @GetMapping("/test/service/create")
        void serviceCreate() throws NoSuchMethodException {
            throwMethodViolations("create", new Object[]{new TestRequest("")}, TestRequest.class);
        }

        @GetMapping("/test/service/find")
        void serviceFind() throws NoSuchMethodException {
            throwMethodViolations("find", new Object[]{0}, int.class);
        }

        @GetMapping("/test/service/create-all")
        void serviceCreateAll() throws NoSuchMethodException {
            throwMethodViolations("createAll", new Object[]{List.of(new TestRequest(""))}, List.class);
        }

        private static void throwMethodViolations(String methodName, Object[] args, Class<?>... parameterTypes)
                throws NoSuchMethodException {
            TestService service = new TestService();
            Method method = TestService.class.getDeclaredMethod(methodName, parameterTypes);
            Set<ConstraintViolation<TestService>> violations = Validation.buildDefaultValidatorFactory()
                    .getValidator()
                    .forExecutables()
                    .validateParameters(service, method, args);
            throw new ConstraintViolationException(violations);
        }

        @GetMapping({"/test/boom", "/api/test/boom"})
        void boom() {
            throw new IllegalStateException("내부 상세 메시지");
        }
    }

    record TestRequest(@NotBlank(message = "이름은 필수입니다.") String name) {
    }

    static class TestService {
        void create(@Valid TestRequest request) {
        }

        void find(@Min(1) int size) {
        }

        void createAll(List<@Valid TestRequest> items) {
        }
    }

    // 클래스 단위 검증 예시: 시작일이 종료일보다 늦으면 실패한다
    @ValidPeriod
    record PeriodRequest(LocalDate from, LocalDate to) {
    }

    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    @Constraint(validatedBy = PeriodValidator.class)
    @interface ValidPeriod {
        String message() default "시작일은 종료일보다 늦을 수 없습니다.";

        Class<?>[] groups() default {};

        Class<? extends Payload>[] payload() default {};
    }

    // Hibernate Validator가 리플렉션으로 생성하므로 public 생성자가 필요하다
    public static class PeriodValidator implements ConstraintValidator<ValidPeriod, PeriodRequest> {
        public PeriodValidator() {
        }

        @Override
        public boolean isValid(PeriodRequest value, ConstraintValidatorContext context) {
            return value == null || value.from() == null || value.to() == null || !value.from().isAfter(value.to());
        }
    }
}
