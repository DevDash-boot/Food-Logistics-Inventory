package com.foodlogistics.account.user;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleRepository extends JpaRepository<Role , Long> {

    Role findByRoleCode(RoleCode roleCode);
}
