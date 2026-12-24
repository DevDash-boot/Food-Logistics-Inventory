package com.foodlogistics.account.auth;

import com.foodlogistics.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;

    /// 토큰 재발급.
    @SecurityRequirements
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<Void>> createRefreshToken(
            @Valid @RequestBody AuthReq.AuthTokenReq req , HttpServletResponse res) {

        AuthRes.TokenRes token = authService.reissue(req.refreshToken());

        res.setHeader(HttpHeaders.AUTHORIZATION , token.accessToken());
        res.setHeader(AuthService.HEADER , token.refreshToken());

        return ApiResponse.ok();
    }

    /// 로그인
    @SecurityRequirements
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthRes.SigninDto>> signin(@Valid @RequestBody AuthReq.SigninDto reqDto , HttpServletResponse res) {
        AuthRes.SigninResult result = authService.signin(reqDto);
        res.setHeader(HttpHeaders.AUTHORIZATION , result.accessToken());
        res.setHeader(AuthService.HEADER , result.refreshToken());
        return ApiResponse.ok(result.signinDto());
    }

    /// 로그아웃
    @SecurityRequirements
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(@Valid @RequestBody AuthReq.AuthTokenReq req){
        authService.logout(req.refreshToken());
        return ApiResponse.ok();
    }
}
