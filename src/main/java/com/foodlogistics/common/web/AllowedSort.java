package com.foodlogistics.common.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// 허용 sort 필드를 컨트롤러 파라미터에 선언하는 애노테이션
// 사용 예: @AllowedSort({"requestedDate", "id"}) Pageable pageable

// @Target은 새로 만드는 어노테이션이 코드의 어느 위치에 적용될 수 있는지
// ElementType.PARAMETER는 매개변수로 한정한다는 뜻
@Target(ElementType.PARAMETER)
// @Retention은 어노테이션이 언제까지 유지될지, RUNTIME으로 실행되는 동안으로 설정
@Retention(RetentionPolicy.RUNTIME)
public @interface AllowedSort {
    String[] value();
}
