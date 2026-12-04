package com.foodlogistics.account.auth;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.foodlogistics.account.user.RoleCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Component
public class JwtUtil {
    public static final String HEADER = "Authorization";
    public static final String TOKEN_PREFIX = "Bearer";

    private final Algorithm algorithm;
    private final Duration accessTokenExp;
    private final JWTVerifier jwtVerifier;
    private final String issuer;

    public JwtUtil(@Value("${jwt.secret}") String secretKey ,
                   @Value("${jwt.access-token-expiration}") Duration accessTokenExp ,
                   @Value("${jwt.issuer}") String issuer){
        this.algorithm = Algorithm.HMAC512(secretKey);
        this.accessTokenExp = accessTokenExp;
        this.issuer = issuer;
        this.jwtVerifier = JWT.require(algorithm)
                .withIssuer(issuer)
                .withClaimPresence("userId")
                .withClaimPresence("exp")
                .withClaimPresence("organizationId")
                .withClaimPresence("loginId")
                .withClaimPresence("roles")
                .build();
    }

    public String createAccessToken(LoginUser loginUser) {
        Instant now = Instant.now();
        String [] roles = loginUser.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).toArray(String[]::new);

        String jwt = JWT.create()
                .withSubject(loginUser.getuserId().toString())
                .withClaim("loginId" , loginUser.getLoginId())
                .withClaim("organizationId" , loginUser.getOrganizationId())
                .withArrayClaim("roles" , roles)
                .withIssuedAt(now)
                .withExpiresAt(now.plus(accessTokenExp))
                .sign(algorithm);

        return TOKEN_PREFIX + jwt;
    }





}
