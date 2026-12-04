package com.foodlogistics.account.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface UserRoleRepository extends JpaRepository<UserRole , Long> {

    @Query("""
    select ur.role.code from UserRole ur 
    where ur.user.id = :userId
""")
    List<RoleCode> findRoleCodesByLoginId(@Param("userId") Long userId);
}
