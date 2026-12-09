package com.foodlogistics.account.user;

import com.foodlogistics.common.response.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;

    @PostMapping("/api/organizations")
    public ResponseEntity<ApiResponse<UserRes.SignupDto>> signup(@Valid @RequestBody UserReq.SignupDto reqDto){
        return ApiResponse.created(userService.signup(reqDto));
    }

    @PostMapping("/api/auth/login")
    public ResponseEntity<ApiResponse<UserRes.SigninDto>> signin(@Valid @RequestBody UserReq.SigninDto reqDto , HttpServletResponse res) {
        UserRes.SigninResult result = userService.signin(reqDto);
        res.setHeader(HttpHeaders.AUTHORIZATION , result.accessToken());
        return ApiResponse.ok(result.signinDto());
    }


}
