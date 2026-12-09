package com.foodlogistics.account.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class UserReq {

    public record SignupDto(
            @NotBlank(message = "ID는 필수입력입니다") String loginId ,

            @Pattern( regexp = "[A-Za-z0-9]+", message = "비밀번호는 영문 대소문자와 숫자만 사용할 수 있습니다.")
            @NotBlank(message = "패스워드는 필수입력입니다")
            @Size(min = 4 , max = 72 , message = "패스워드는 4자 이상 72자 이하여야 합니다")
            String password ,

            @NotBlank(message = "사용자 이름을 입력해주세요") String name ,
            @NotBlank(message = "가입할 조직의 이름을 입력해주세요") String organizationName){}

    public record SigninDto(
            @NotBlank(message = "ID는 필수입력입니다") String loginId ,
            @NotBlank(message = "패스워드는 필수입력입니다") @Size(min = 4 , message = "패스워드는 4자 이상입니다") String password ){}

}
