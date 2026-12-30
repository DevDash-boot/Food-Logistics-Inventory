package com.foodlogistics.common.web;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.jspecify.annotations.Nullable;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.List;

// page·size·sort 원본 요청 파라미터를 검증해 Pageable 을 만드는 리졸버
public class ValidatedPageableArgumentResolver implements HandlerMethodArgumentResolver {

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;

    // 이 리졸버가 담당할 파라미터인지 판단한다.
    // @AllowedSort 가 붙은 Pageable 파라미터만 담당하므로, 애노테이션이 없는 기존 컨트롤러는 영향을 받지 않는다.
    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(AllowedSort.class) && parameter.getParameterType().equals(Pageable.class);
    }

    @Override
    public @Nullable Object resolveArgument(MethodParameter parameter, @Nullable ModelAndViewContainer mavContainer, NativeWebRequest webRequest, @Nullable WebDataBinderFactory binderFactory) throws Exception {
        // 1) 요청의 원본 문자열을 그대로 읽는다. (없으면 null)
        String pageParam = webRequest.getParameter("page");
        String sizeParam = webRequest.getParameter("size");
        String[] sortParam = webRequest.getParameterValues("sort");

        // 2) page·size 를 정수로 바꾼다. 값이 없으면 기본값, 숫자가 아니거나 범위를 벗어나면 400 (parseInt 에서 처리)
        int page = parseInt(pageParam, DEFAULT_PAGE, 0, Integer.MAX_VALUE, "page");
        int size = parseInt(sizeParam, DEFAULT_SIZE, 1, MAX_SIZE, "size");

        // 3) 컨트롤러 파라미터에 선언된 허용 정렬 필드 목록, 예: @AllowedSort({"requestedDate", "id"})
        String[] allowed = parameter.getParameterAnnotation(AllowedSort.class).value();

        // 4) sort 파싱. 안 보냈으면 @PageableDefault 정렬, 없으면 정렬 없음
        Sort sort = Sort.unsorted();
        PageableDefault defaults = parameter.getParameterAnnotation(PageableDefault.class);
        if ((sortParam == null || sortParam.length == 0) && defaults != null && defaults.sort().length > 0) {
            sort = Sort.by(defaults.direction(), defaults.sort());
        }
        if (sortParam != null && sortParam.length > 0) {
            // 정책: sort 는 하나만 허용한다. (sort=a,asc&sort=b,desc 는 400)
            if (sortParam.length > 1) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "sort는 하나만 지정할 수 있습니다.");
            }
            // "requestedDate,desc" → parts[0]=필드, parts[1]=방향(생략하면 asc)
            String[] parts = sortParam[0].split(",", -1);
            String field = parts[0].trim();
            String direction = parts.length > 1 ? parts[1].trim() : "asc";

            if (allowed.length == 0) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "이 목록은 sort를 지원하지 않습니다.");
            }
            if (!List.of(allowed).contains(field)) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "sort 필드는 " + String.join(", ", allowed) + " 만 허용합니다.");
            }
            if (!direction.equalsIgnoreCase("asc") && !direction.equalsIgnoreCase("desc")) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "sort 방향은 asc 또는 desc여야 합니다.");
            }
            sort = Sort.by(Sort.Direction.fromString(direction), field);
        }
        // 5) 검증을 통과한 값으로 Pageable 을 만들어 컨트롤러에 넘긴다.
        return PageRequest.of(page, size, sort);
    }

    // 문자열을 min~max 범위의 정수로 바꾼다.
    private int parseInt(String value, int defaultValue, int min, int max, String name) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            int n = Integer.parseInt(value.trim());
            if (n >= min && n <= max) {
                return n;
            }
        } catch (NumberFormatException e) {
            // 숫자가 아닌 경우: 여기서 멈추지 않고 아래 throw 로 넘어가 400 으로 처리한다.
        }
        throw new ApiException(ErrorCode.VALIDATION_FAILED, name + "는 " +
                min + " 이상 " + max + " 이하의 정수여야 합니다.");
    }
}
