package com.foodlogistics.account.user;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User , Long> {
    Optional<User> findByLoginId(String loginId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findWithLockByLoginId(String loginId);

    boolean existsByLoginId(String loginId);

    Optional<User> findByIdAndOrganizationId(Long userId , Long orgId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findWithLockByIdAndOrganizationId(Long userId, Long orgId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select u from User u
            where u.id = (select rt.user.id from RefreshToken rt where rt.token = :token)
            """)
    Optional<User> findWithLockByRefreshToken(@Param("token") String token);

    @Query("""
    select u from User u
    where u.organization.id = :orgId and
    (:keyword is null or u.name like concat('%' , :keyword , '%') or u.loginId like concat('%' , :keyword , '%')) and
    (:status is null or u.status = :status) and
    (:roleCode is null or exists(
    select 1 from UserRole ur
    where ur.user = u and ur.role.roleCode = :roleCode
    ))
""")
    Page<User> findAllByKeyword(@Param("orgId") Long orgId , @Param("keyword") String keyword ,
                                @Param("status") UserStatus status , @Param("roleCode") RoleCode roleCode , Pageable pageable);
}
