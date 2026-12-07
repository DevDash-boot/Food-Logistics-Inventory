package com.foodlogistics.account.auth;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.foodlogistics.account.user.RoleCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;


@Component
public class JwtUtil {
    public static final String HEADER = "Authorization";
    public static final String TOKEN_PREFIX = "Bearer ";

    private final Algorithm algorithm;
    private final Duration accessTokenExp;
    private final JWTVerifier jwtVerifier;
    private final String issuer; // JWT 토큰 발급 주체.(food-logistics)

    public JwtUtil(@Value("${jwt.secret}") String secretKey ,
                   @Value("${jwt.access-token-expiration}") Duration accessTokenExp ,
                   @Value("${jwt.issuer}") String issuer){
        this.algorithm = Algorithm.HMAC512(secretKey);
        this.accessTokenExp = accessTokenExp;
        this.issuer = issuer;
        this.jwtVerifier = JWT.require(algorithm)
                .withIssuer(issuer)
                .withClaimPresence("sub")
                .withClaimPresence("exp")
                .withClaimPresence("organizationId")
                .withClaimPresence("loginId")
                .withClaimPresence("roles")
                .build();
    }

    public String createAccessToken(LoginUser loginUser) {
        Instant now = Instant.now();

        // GrantedAuthority타입의 role을 jwt에 담을때 String 배열로 담기 위해.
        String [] roles = loginUser.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).toArray(String[]::new);

        String jwt = JWT.create()
                .withSubject(loginUser.getUserId().toString())
                .withClaim("loginId" , loginUser.getLoginId())
                .withClaim("organizationId" , loginUser.getOrganizationId())
                .withArrayClaim("roles" , roles)
                .withIssuer(issuer)
                .withIssuedAt(now)
                .withExpiresAt(now.plus(accessTokenExp))
                .sign(algorithm);

        return TOKEN_PREFIX + jwt;
    }

    /**
     * JwtFilter에서 Bearer를 제거한 jwt를 넘겨줄거임. + jwt 검증(verify)후 사용자 인증에 필요한 정보(JwtPrincipal)만 추출.
     * 여기서 사용자 검증 + 토큰 유효성 검증 + 검증 모두 통과시 인증객체(JwtPrincipal)생성.
     * JwtFilter에서 할일이 줄어듦.
     */

    public JwtPrincipal jwtVerify(String jwt){
        DecodedJWT decodedJWT = jwtVerifier.verify(jwt); // verify : jwt를 디코딩 + 검증(페이로드 , 서명 , 알고리즘 등)
        Long userId;

        // 이 예외는 필터과정에서 생기는 예외이므로 여기서 직접 처리.
        try {userId = Long.valueOf(decodedJWT.getSubject());}
        catch (NumberFormatException e) {throw new JWTVerificationException("유효하지 않은 사용자ID 입니다");}

        String loginId = decodedJWT.getClaim("loginId").asString();
        Long organizationId = decodedJWT.getClaim("organizationId").asLong();
        List<String> roles = decodedJWT.getClaim("roles").asList(String.class);

        if(userId <= 0 ||
           loginId == null || loginId.isBlank() ||
           organizationId == null || organizationId <= 0 ||
           roles == null || roles.stream().anyMatch(r -> r == null || r.isBlank()) ||
           decodedJWT.getExpiresAt() == null) {
            throw new JWTVerificationException("유효하지 않은 토큰입니다");
        }

        List<GrantedAuthority> authorities = roles.stream().<GrantedAuthority>map(SimpleGrantedAuthority::new).toList();

        return new JwtPrincipal(userId, organizationId, loginId, authorities);
    }
}
