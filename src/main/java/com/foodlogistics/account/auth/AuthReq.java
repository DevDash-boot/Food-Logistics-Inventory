package com.foodlogistics.account.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class AuthReq {
    public record AuthTokenReq(@NotBlank(message = "토큰이 없습니다") String refreshToken) {}

    public record SigninDto(
            @NotBlank(message = "ID는 필수입력입니다") String loginId ,
            @NotBlank(message = "패스워드는 필수입력입니다") @Size(min = 4 , message = "패스워드는 4자 이상입니다") String password ){}
}
