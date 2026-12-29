package com.foodlogistics.outbound.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class CustomerReq {

    private CustomerReq() {
    }

    // 출고처 등록
    @Schema(name = "CustomerCreateDto")
    public record CreateDto(
            @NotBlank(message = "출고처 코드는 필수입니다.")
            @Size(max = 50, message = "출고처 코드는 50자 이하입니다.") String code,
            @NotBlank(message = "출고처 이름은 필수입니다.")
            @Size(max = 100, message = "출고처 이름은 100자 이하입니다.") String name,
            @Size(max = 255, message = "출고처 주소는 255자 이하입니다.") String address) {
        public CreateDto {
            code = strip(code);
            name = strip(name);
            address = strip(address);
        }
    }

    // 출고처 검색 조건
    @Schema(name = "CustomerSearchDto")
    public record SearchDto(
            String keyword,
            Boolean active) {
    }

    // 출고처 수정
    @Schema(name = "CustomerUpdateDto")
    public record UpdateDto(@NotBlank(message = "출고처 이름은 필수입니다.")
                            @Size(max = 100, message = "출고처 이름은 100자 이하입니다.") String name,
                            @Size(max = 255, message = "출고처 주소는 255자 이하입니다.") String address) {
        public UpdateDto {
            name = strip(name);
            address = strip(address);
        }
    }

    // 앞뒤 공백 제거
    private static String strip(String value) {
        return value == null ? null : value.strip();
    }
}
