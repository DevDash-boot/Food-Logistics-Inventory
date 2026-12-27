package com.foodlogistics.account.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface UserRoleRepository extends JpaRepository<UserRole , Long> {
    @Query("""
    select ur.role.roleCode from UserRole ur 
    where ur.user.id = :userId
""")
    List<RoleCode> findRoleCodesByUserId(@Param("userId") Long userId);

    @Query("""
    select count(ur) from UserRole ur
    where ur.user.organization.id = :orgId and ur.user.status = ACTIVE and ur.role.roleCode = ORG_ADMIN
""")
    int countActiveAdmins(@Param("orgId") Long orgId);

    @Modifying
    @Query("""
        delete from UserRole ur
        where ur.user.id = :userId
""")
    void deleteByUserId(@Param("userId") Long userId);

    @Query("""
       select ur from UserRole ur join fetch ur.role r
        where ur.user.id in :userIds
""")
    List<UserRole> findAllByUserId(@Param("userIds") List<Long> userIds);
}
