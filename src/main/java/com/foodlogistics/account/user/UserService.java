package com.foodlogistics.account.user;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.auth.JwtUtil;
import com.foodlogistics.account.auth.LoginUser;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final OrganizationRepository organizationRepository;
    private final UserRoleRepository userRoleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;

    /// 조직 , 유저 가입.
    @Transactional
    public UserRes.SignupDto signup(UserReq.SignupDto signupDto) {
        // 중복 ID 검사.
        userRepository.findByLoginId(signupDto.loginId())
                .ifPresent(u ->  {throw new ApiException(ErrorCode.CONFLICT , "이미 존재하는 ID입니다");});

        // 조직 생성.
        Organization organization = new Organization(signupDto.organizationName());
        organizationRepository.save(organization);

        // 사용자 생성.
        User user = User.builder()
                .loginId(signupDto.loginId())
                .encodedPassword(passwordEncoder.encode(signupDto.password()))
                .organization(organization)
                .name(signupDto.name())
                .build();

        userRepository.save(user);

        // 초기 등록유저는 "관리자"이므로 관리자 권한 부여하여 UserRole 생성.  UserRole생성에 필요한 관리자권한의 role 추출.
        Role role = roleRepository.findByRoleCode(RoleCode.ORG_ADMIN);

        userRoleRepository.save(new UserRole(user, role));

        return new UserRes.SignupDto(
                user.getId() , user.getLoginId() , user.getName() , organization.getId() , organization.getName());
    }

    /// 로그인.
    @Transactional
    public UserRes.SigninResult signin(UserReq.SigninDto signinDto) {
        // 인증객체 생성.
        UsernamePasswordAuthenticationToken token =
                new UsernamePasswordAuthenticationToken(signinDto.loginId() , signinDto.password());

        // 인증객체로 검증실행.(provider가 Dao기반으로 검증 후 통과시 credential의 password는 제거 후 principal에 정보 저장)
        Authentication authentication = authenticationManager.authenticate(token);

        LoginUser loginUser = (LoginUser) authentication.getPrincipal();

        String accessToken = jwtUtil.createAccessToken(loginUser); // 토큰 생성.

        // API 명세서대로 userId , loginId , name
        return new UserRes.SigninResult(
                accessToken , new UserRes.SigninDto(loginUser.getUserId() , loginUser.getLoginId() , loginUser.getName()));
    }

    /// 내 정보 조회.
    public UserRes.MyInfoDto myInfo(Long userId){
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND , "내 정보조회에 실패했습니다"));

        List<RoleCode> roleCodes = userRoleRepository.findRoleCodesByUserId(user.getId());

        return new UserRes.MyInfoDto(user.getId() , user.getLoginId() , user.getName() ,
                user.getOrganization().getId() , user.getOrganization().getName() , roleCodes);
    }


    /// 조직관리자의 직원 생성.
    @Transactional
    public UserRes.CreateUserDto createUser(Long orgId , UserReq.CreateUserDto reqDto) {
        // 유저의 Id중복체크.
        userRepository.findByLoginId(reqDto.loginId()).ifPresent(u -> {throw new ApiException(ErrorCode.CONFLICT , "이미 존재하는 ID입니다");});

        // 조직 찾기.
        Organization org = organizationRepository.findById(orgId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND , "존재하지 않는 조직입니다"));

        // 유저 생성.
        User user = User.builder()
                .loginId(reqDto.loginId())
                .encodedPassword(passwordEncoder.encode(reqDto.password()))
                .organization(org)
                .name(reqDto.name())
                .build();

        userRepository.save(user);

        // 관리자가 등록한 권한들을 조회후 UserRole 생성.
        for(RoleCode rc : reqDto.roleCodes()) {
            Role role = roleRepository.findByRoleCode(rc);
            userRoleRepository.save(new UserRole(user, role));
        }

        return new UserRes.CreateUserDto(user.getId() , user.getName() , user.getLoginId() , org.getId() , org.getName() , reqDto.roleCodes());
    }
}
