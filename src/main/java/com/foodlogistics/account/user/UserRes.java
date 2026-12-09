package com.foodlogistics.account.user;

import java.util.List;
import java.util.Set;

public class UserRes {
    public record SignupDto(Long id , String loginId , String name , Long organizationId , String organizationName){}

    public record SigninDto(Long id , String loginId , String name){}

    public record SigninResult(String accessToken , SigninDto signinDto){}

    public record MyInfoDto(
            Long id , String loginId , String name , Long organizationId , String organizationName , List<RoleCode> roleCodes){}

    public record CreateUserDto (Long id , String name , String loginId , Long organizationId , String organizationName , Set<RoleCode> roleCodes) {}
}
