package com.foodlogistics.account.user;

public class UserRes {
    public record SignupDto(Long id , String loginId , String name , Long organizationId , String organizationName){}

    public record SigninDto(Long id , String loginId , String name){}

    public record SigninResult(String accessToken , SigninDto signinDto){}
}
