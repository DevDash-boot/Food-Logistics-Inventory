package com.foodlogistics.account.user;

import java.util.List;
import java.util.Set;

public class UserRes {

    public record MyInfoDto(
            Long id , String loginId , String name , Long organizationId , String organizationName , List<RoleCode> roleCodes){}

    public record SignupDto(Long id , String loginId , String name , Long organizationId , String organizationName){}

    public record CreateUserDto (Long id , String name , String loginId , Long organizationId , String organizationName , Set<RoleCode> roleCodes) {}

    public record SearchUser(Long id , String loginId , String name , UserStatus status , List<RoleCode> roleCodes) {
        public static SearchUser of(User user , List<RoleCode> roleCodes){
            return new SearchUser(user.getId() , user.getLoginId() , user.getName() ,
                    user.getStatus() , roleCodes);
        }
    }
}
