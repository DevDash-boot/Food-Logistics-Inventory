package com.foodlogistics.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.Pageable;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

// Pageable을 받는 컨트롤러 파라미터가 모두 AllowedSort를 쓰는지 확인한다. (#14 14-3)
// 허용 목록이 없으면 임의 필드로 정렬이 열릴 수 있어 PR에서 빠진 곳을 바로 잡는다.
@SpringBootTest
class AllowedSortUsageTest {

    // 알려진 위반, 지금은 없다. 새 위반을 임시로 허용해야 할 때만 사유와 함께 넣는다.
    private static final Set<String> KNOWN_VIOLATIONS = Set.of();

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    // Pageable 파라미터가 있는데 AllowedSort가 없는 핸들러, 컨트롤러 단위로 모은다.
    private TreeSet<String> controllersMissingAllowedSort() {
        TreeSet<String> missing = new TreeSet<>();
        for (HandlerMethod handler : handlerMapping.getHandlerMethods().values()) {
            for (MethodParameter parameter : handler.getMethodParameters()) {
                if (Pageable.class.isAssignableFrom(parameter.getParameterType())
                        && !parameter.hasParameterAnnotation(AllowedSort.class)) {
                    missing.add(handler.getBeanType().getSimpleName());
                }
            }
        }
        return missing;
    }

    @Test
    void Pageable을_받는_컨트롤러는_알려진_위반을_빼고_모두_AllowedSort를_쓴다() {
        TreeSet<String> newViolations = controllersMissingAllowedSort();
        newViolations.removeAll(KNOWN_VIOLATIONS);

        assertThat(newViolations)
                .as("Pageable 파라미터에 @AllowedSort가 없는 새 컨트롤러")
                .isEmpty();
    }

    @Test
    void 알려진_위반_목록에_이미_고친_컨트롤러가_남아_있지_않다() {
        TreeSet<String> fixed = new TreeSet<>(KNOWN_VIOLATIONS);
        fixed.removeAll(controllersMissingAllowedSort());

        assertThat(fixed)
                .as("이제 AllowedSort를 쓰므로 KNOWN_VIOLATIONS에서 지울 컨트롤러")
                .isEmpty();
    }
}
