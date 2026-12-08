package com.foodlogistics.account.auth;

import org.springframework.security.core.GrantedAuthority;

import java.util.List;


public record JwtPrincipal(Long userId , Long organizationId , String loginId , List<GrantedAuthority> authorities) {}
