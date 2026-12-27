package com.foodlogistics.account.user;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.common.web.AllowedSort;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;

    /// 최초 - 조직가입 + 관리자 가입.
    @SecurityRequirements
    @PostMapping("/api/organizations")
    public ResponseEntity<ApiResponse<UserRes.SignupDto>> signup(@Valid @RequestBody UserReq.SignupDto reqDto){
        return ApiResponse.created(userService.signup(reqDto));
    }

    /// 내 정보확인.
    @GetMapping("/api/users/me")
    public ResponseEntity<ApiResponse<UserRes.MyInfoDto>> myInfo(@AuthenticationPrincipal JwtPrincipal jwtPrincipal){
        return ApiResponse.ok(userService.myInfo(jwtPrincipal.userId()));
    }

    /// 직원생성(관리자 전용기능)
    @PostMapping("/api/users")
    public ResponseEntity<ApiResponse<UserRes.CreateUserDto>> create(@Valid @RequestBody UserReq.CreateUserDto reqDto ,
                                                                     @AuthenticationPrincipal JwtPrincipal jwtPrincipal){
        return ApiResponse.created(userService.createUser(jwtPrincipal.organizationId() , reqDto));
    }

    /// 사용자 계정 활성화 및 비활성화(관리자 전용)
    @PatchMapping("/api/users/{id}/status")
    public ResponseEntity<ApiResponse<Void>> changeStatus(@PathVariable("id")Long userId ,
                                                          @AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
                                                          @Valid @RequestBody UserReq.ChangeStatus statusDto) {
        userService.changeStatus(jwtPrincipal , userId , statusDto);
        return ApiResponse.ok();
    }

    /// 사용자 역할 변경(관리자 전용)
    @PatchMapping("/api/users/{id}/roles")
    public ResponseEntity<ApiResponse<Void>> changeRoles(@PathVariable("id")Long userId ,
                                                         @AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
                                                         @Valid @RequestBody UserReq.ChangeRolesDto rolesDto) {
        userService.changeRoles(jwtPrincipal , userId , rolesDto);
        return ApiResponse.ok();
    }

    /// 사용자 조회.
    @GetMapping("/api/users")
    public ResponseEntity<ApiResponse<PageResponse<UserRes.SearchUser>>> searchUser(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
            @RequestParam(required = false) String keyword ,
            @RequestParam(required = false) UserStatus status ,
            @RequestParam(required = false) RoleCode roleCode ,
            @ParameterObject @AllowedSort({"id"}) Pageable pageable) {
        Page<UserRes.SearchUser> res = userService.searchUser(jwtPrincipal , keyword , status , roleCode , pageable);
        return ApiResponse.ok(PageResponse.from(res));
    }

}
