package com.foodlogistics.account.auth;

public class AuthRes {
    public record TokenRes(String accessToken , String refreshToken) {}

    public record SigninDto(Long id , String loginId , String name){}

    public record SigninResult(String accessToken , String refreshToken , SigninDto signinDto){}
}
