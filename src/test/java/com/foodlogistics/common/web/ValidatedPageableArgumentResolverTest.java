package com.foodlogistics.common.web;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// page·size·sort 검증 규칙을 리졸버만 따로 떼어 확인한다. (스프링 컨텍스트 없이 빠르게 실행)
class ValidatedPageableArgumentResolverTest {

    private final ValidatedPageableArgumentResolver resolver = new ValidatedPageableArgumentResolver();

    // 리졸버가 읽을 @AllowedSort 가 붙은 파라미터를 만들기 위한 더미 메서드들
    @SuppressWarnings("unused")
    void withAllowedSort(@AllowedSort({"requestedDate", "id"}) Pageable pageable) {
    }

    @SuppressWarnings("unused")
    void withoutAllowedSort(Pageable pageable) {
    }

    @SuppressWarnings("unused")
    void notPageable(@AllowedSort({"id"}) String text) {
    }

    private MethodParameter parameterOf(String methodName, Class<?> type) throws Exception {
        return new MethodParameter(getClass().getDeclaredMethod(methodName, type), 0);
    }

    // 쿼리 파라미터를 name, value 쌍으로 받아 요청을 만들고 리졸버를 호출한다
    private Pageable resolve(String... nameValuePairs) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        for (int i = 0; i < nameValuePairs.length; i += 2) {
            request.addParameter(nameValuePairs[i], nameValuePairs[i + 1]);
        }
        return (Pageable) resolver.resolveArgument(
                parameterOf("withAllowedSort", Pageable.class), null, new ServletWebRequest(request), null);
    }

    // 검증 실패는 모두 VALIDATION_FAILED(400)이어야 한다
    private void assertValidationFailed(String... nameValuePairs) {
        assertThatThrownBy(() -> resolve(nameValuePairs))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    @SuppressWarnings("unused")
    void withDefaultSort(@AllowedSort({"requestedAt", "id"})
                         @PageableDefault(sort = "requestedAt", direction = Sort.Direction.DESC) Pageable pageable) {
    }

    @Test
    void sort를_생략하면_PageableDefault의_정렬을_쓴다() throws Exception {
        Pageable pageable = (Pageable) resolver.resolveArgument(
                parameterOf("withDefaultSort", Pageable.class), null,
                new ServletWebRequest(new MockHttpServletRequest()), null);

        assertThat(pageable.getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "requestedAt"));
    }

    // ---- supportsParameter ----

    @Test
    void AllowedSort가_붙은_Pageable만_담당한다() throws Exception {
        assertThat(resolver.supportsParameter(parameterOf("withAllowedSort", Pageable.class))).isTrue();
        assertThat(resolver.supportsParameter(parameterOf("withoutAllowedSort", Pageable.class))).isFalse();
        assertThat(resolver.supportsParameter(parameterOf("notPageable", String.class))).isFalse();
    }

    // ---- 정상 ----

    @Test
    void 파라미터를_생략하면_기본값을_쓴다() throws Exception {
        Pageable pageable = resolve();

        assertThat(pageable.getPageNumber()).isEqualTo(0);
        assertThat(pageable.getPageSize()).isEqualTo(20);
        assertThat(pageable.getSort()).isEqualTo(Sort.unsorted());
    }

    @Test
    void 허용된_값은_그대로_통과한다() throws Exception {
        Pageable pageable = resolve("page", "2", "size", "100", "sort", "requestedDate,desc");

        assertThat(pageable.getPageNumber()).isEqualTo(2);
        assertThat(pageable.getPageSize()).isEqualTo(100);
        assertThat(pageable.getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "requestedDate"));
    }

    @Test
    void 정렬_방향을_생략하면_asc이고_대소문자는_구분하지_않는다() throws Exception {
        assertThat(resolve("sort", "id").getSort()).isEqualTo(Sort.by(Sort.Direction.ASC, "id"));
        assertThat(resolve("sort", "id,DESC").getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "id"));
    }

    @Test
    void 쉼표만_있거나_방향이_빈_sort는_400이다() {
        assertValidationFailed("sort", ",");
        assertValidationFailed("sort", ",,");
        assertValidationFailed("sort", "id,");
    }

    // ---- page ----

    @Test
    void page가_음수이면_400이다() {
        assertValidationFailed("page", "-1");
    }

    @Test
    void page가_숫자가_아니면_400이다() {
        assertValidationFailed("page", "abc");
    }

    // ---- size (경계값) ----

    @Test
    void size_최소값_1은_통과한다() throws Exception {
        assertThat(resolve("size", "1").getPageSize()).isEqualTo(1);
    }

    @Test
    void size가_0이면_400이다() {
        assertValidationFailed("size", "0");
    }

    @Test
    void size가_101이면_400이다() {
        assertValidationFailed("size", "101");
    }

    @Test
    void size가_숫자가_아니면_400이다() {
        assertValidationFailed("size", "abc");
    }

    @Test
    void size가_정수_범위를_넘어도_500이_아니라_400이다() {
        assertValidationFailed("size", "99999999999");
    }

    // ---- sort ----

    @Test
    void 허용하지_않은_sort_필드는_400이다() {
        assertValidationFailed("sort", "unknown,asc");
    }

    @Test
    void sort_방향이_asc_desc가_아니면_400이다() {
        assertValidationFailed("sort", "id,up");
    }

    @Test
    void sort_필드가_비어_있으면_400이다() {
        assertValidationFailed("sort", ",asc");
    }

    @Test
    void sort를_두_개_이상_보내면_400이다() {
        assertValidationFailed("sort", "id,asc", "sort", "requestedDate,desc");
    }
}
