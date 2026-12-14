package com.foodlogistics.account.user;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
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

    @SecurityRequirements
    @PostMapping("/api/organizations")
    public ResponseEntity<ApiResponse<UserRes.SignupDto>> signup(@Valid @RequestBody UserReq.SignupDto reqDto){
        return ApiResponse.created(userService.signup(reqDto));
    }

    @SecurityRequirements
    @PostMapping("/api/auth/login")
    public ResponseEntity<ApiResponse<UserRes.SigninDto>> signin(@Valid @RequestBody UserReq.SigninDto reqDto , HttpServletResponse res) {
        UserRes.SigninResult result = userService.signin(reqDto);
        res.setHeader(HttpHeaders.AUTHORIZATION , result.accessToken());
        return ApiResponse.ok(result.signinDto());
    }

    @GetMapping("/api/users/me")
    public ResponseEntity<ApiResponse<UserRes.MyInfoDto>> myInfo(@AuthenticationPrincipal JwtPrincipal jwtPrincipal){
        return ApiResponse.ok(userService.myInfo(jwtPrincipal.userId()));
    }

    @PostMapping("/api/users")
    public ResponseEntity<ApiResponse<UserRes.CreateUserDto>> create(@Valid @RequestBody UserReq.CreateUserDto reqDto ,
                                                                     @AuthenticationPrincipal JwtPrincipal jwtPrincipal){
        return ApiResponse.created(userService.createUser(jwtPrincipal.organizationId() , reqDto));
    }
}
