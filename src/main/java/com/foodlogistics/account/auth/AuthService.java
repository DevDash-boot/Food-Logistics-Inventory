package com.foodlogistics.account.auth;

import com.foodlogistics.account.user.*;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {
    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;

    @Value("${jwt.refresh-token-expiration}")
    private Duration refreshTokenExpirations;
    public static final String HEADER = "Refresh-Token";

    /// 리프레시 토큰 생성.
    private String createRefreshToken(User user , Instant expiredAt){
        RefreshToken refreshToken = RefreshToken.builder()
                .token(UUID.randomUUID().toString())
                .user(user)
                .expiredAt(expiredAt)
                .build();

        refreshTokenRepository.save(refreshToken);
        return refreshToken.getToken();
    }


    /// [액세스 토큰 , 리프레시 토큰] 재발급.
    @Transactional
    public AuthRes.TokenRes reissue(String currentRefreshToken) {
        if (currentRefreshToken == null || currentRefreshToken.isBlank()) {
            throw new ApiException(ErrorCode.REFRESH_TOKEN_INVALID);
        }

        // 비활성화와 같은 순서로 사용자부터 잠근 뒤, 대기 중 토큰이 폐기됐는지 다시 확인한다.
        User user = userRepository.findWithLockByRefreshToken(currentRefreshToken)
                .orElseThrow(() -> new ApiException(ErrorCode.REFRESH_TOKEN_INVALID));
        RefreshToken refreshToken = refreshTokenRepository.findWithLockByToken(currentRefreshToken)
                .orElseThrow(() -> new ApiException(ErrorCode.REFRESH_TOKEN_INVALID));

        if(refreshToken.isExpired()) throw new ApiException(ErrorCode.REFRESH_TOKEN_INVALID);

        if(user.getStatus() != UserStatus.ACTIVE) {
            throw new ApiException(ErrorCode.FORBIDDEN , "현재 계정은 비활성화 상태입니다");
        }

        List<RoleCode> roleCodes = userRoleRepository.findRoleCodesByUserId(user.getId());

        LoginUser loginUser = new LoginUser(user , roleCodes);

        refreshTokenRepository.delete(refreshToken); // 기존 리프레시 토큰 지움.

        String newAccessToken = jwtUtil.createAccessToken(loginUser);
        String newRefreshToken = createRefreshToken(user , Instant.now().plus(refreshTokenExpirations));

        return new AuthRes.TokenRes(newAccessToken , newRefreshToken);
    }


    /// 로그인.
    // 잘못된 비밀번호로 인증이 실패해도 실패 횟수와 잠금 시각은 저장한다.
    @Transactional(noRollbackFor = BadCredentialsException.class)
    public AuthRes.SigninResult signin(AuthReq.SigninDto signinDto) {
        var account = userRepository.findWithLockByLoginId(signinDto.loginId());
        if (account.isPresent() && account.get().isLoginLocked(Instant.now())) {
            throw new BadCredentialsException("로그인 실패");
        }
        // 인증객체 생성.
        UsernamePasswordAuthenticationToken token =
                new UsernamePasswordAuthenticationToken(signinDto.loginId() , signinDto.password());

        // 인증객체로 검증실행.(provider가 Dao기반으로 검증 후 통과시 credential의 password는 제거 후 principal에 정보 저장)
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(token);
        } catch (BadCredentialsException e) {
            account.ifPresent(user -> user.recordLoginFailure(Instant.now()));
            throw e;
        }

        LoginUser loginUser = (LoginUser) authentication.getPrincipal();

        User user = account.orElseThrow(() -> new BadCredentialsException("로그인 실패"));
        user.resetLoginFailures();

        // 토큰 생성.
        String accessToken = jwtUtil.createAccessToken(loginUser);
        String refreshToken = createRefreshToken(user , Instant.now().plus(refreshTokenExpirations));

        // API 명세서대로 userId , loginId , name
        return new AuthRes.SigninResult(
                accessToken , refreshToken ,
                new AuthRes.SigninDto(loginUser.getUserId() , loginUser.getLoginId() , loginUser.getName()));
    }


    /// 로그아웃.
    @Transactional
    public void logout(String refreshToken){
        refreshTokenRepository.deleteByToken(refreshToken);
    }
}
