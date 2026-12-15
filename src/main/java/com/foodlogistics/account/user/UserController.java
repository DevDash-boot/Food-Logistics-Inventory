package com.foodlogistics.account.user;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;

    // 최초 - 조직가입 + 관리자 가입.
    @PostMapping("/api/organizations")
    public ResponseEntity<ApiResponse<UserRes.SignupDto>> signup(@Valid @RequestBody UserReq.SignupDto reqDto){
        return ApiResponse.created(userService.signup(reqDto));
    }

    // 로그인
    @PostMapping("/api/auth/login")
    public ResponseEntity<ApiResponse<UserRes.SigninDto>> signin(@Valid @RequestBody UserReq.SigninDto reqDto , HttpServletResponse res) {
        UserRes.SigninResult result = userService.signin(reqDto);
        res.setHeader(HttpHeaders.AUTHORIZATION , result.accessToken());
        return ApiResponse.ok(result.signinDto());
    }

    // 내 정보확인.
    @GetMapping("/api/users/me")
    public ResponseEntity<ApiResponse<UserRes.MyInfoDto>> myInfo(@AuthenticationPrincipal JwtPrincipal jwtPrincipal){
        return ApiResponse.ok(userService.myInfo(jwtPrincipal.userId()));
    }

    // 직원생성(관리자 전용기능)
    @PostMapping("/api/users")
    public ResponseEntity<ApiResponse<UserRes.CreateUserDto>> create(@Valid @RequestBody UserReq.CreateUserDto reqDto ,
                                                                     @AuthenticationPrincipal JwtPrincipal jwtPrincipal){
        return ApiResponse.created(userService.createUser(jwtPrincipal.organizationId() , reqDto));
    }
}
