package com.foodlogistics.account.user;

import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Set;

public class UserReq {

    public record SignupDto(
            @NotBlank(message = "ID는 필수입력입니다") @Size(max = 255) String loginId,

            @NotBlank(message = "비밀번호는 필수입니다")
            @Pattern(regexp = "[!-~]+", message = "비밀번호는 영문, 숫자, 특수문자를 사용할 수 있습니다")
            @Size(min = 8, max = 72, message = "비밀번호는 8~72자여야 합니다") String password,

            @NotBlank(message = "사용자 이름을 입력해주세요") @Size(max = 255) String name,
            @NotBlank(message = "가입할 조직의 이름을 입력해주세요") @Size(max = 255) String organizationName) {}

    public record CreateUserDto(
            @NotBlank(message = "ID는 필수입력입니다") @Size(max = 255 , message = "로그인ID는 255자 이하입니다") String loginId ,

            @NotBlank(message = "비밀번호는 필수입니다")
            @Pattern(regexp = "[!-~]+", message = "비밀번호는 영문, 숫자, 특수문자를 사용할 수 있습니다")
            @Size(min = 8, max = 72, message = "비밀번호는 8~72자여야 합니다") String password,

            @NotBlank(message = "사용자 이름을 입력해주세요") @Size(max = 255 , message = "직원명은 255자 이하입니다") String name ,
            @NotEmpty(message = "직원 생성시 권한부여는 필수입니다.") Set<@NotNull RoleCode> roleCodes) {} // 같은 권한을 2개이상 갖는 중복 방지.

    // 사용자 계정 활성화,비활성화(관리자 전용)
    public record ChangeStatus(
            @NotNull(message = "수정할 사용자계정 상태는 필수입력입니다") UserStatus status,
            @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String adminPassword) {
        @Override public String toString() { return "ChangeStatus[status=" + status + "]"; }
    }

    // 사용자 역할 변경(관리자 전용)
    public record ChangeRolesDto(
            @NotEmpty(message = "수정할 사용자역할은 필수입력입니다") List<@NotNull RoleCode> roleCodes,
            @JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String adminPassword) {
        @Override public String toString() { return "ChangeRolesDto[roleCodes=" + roleCodes + "]"; }
    }

}
