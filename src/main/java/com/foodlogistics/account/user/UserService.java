package com.foodlogistics.account.user;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.auth.RefreshTokenRepository;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final OrganizationRepository organizationRepository;
    private final UserRoleRepository userRoleRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;

    /// 조직 , 유저 가입.
    @Transactional
    public UserRes.SignupDto signup(UserReq.SignupDto signupDto) {
        // 중복 ID 검사.
        userRepository.findByLoginId(signupDto.loginId())
                .ifPresent(u -> {
                    throw new ApiException(ErrorCode.CONFLICT, "이미 존재하는 ID입니다");
                });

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
                user.getId(), user.getLoginId(), user.getName(), organization.getId(), organization.getName());
    }


    /// 내 정보 조회.
    public UserRes.MyInfoDto myInfo(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "내 정보조회에 실패했습니다"));

        List<RoleCode> roleCodes = userRoleRepository.findRoleCodesByUserId(user.getId());

        return new UserRes.MyInfoDto(user.getId(), user.getLoginId(), user.getName(),
                user.getOrganization().getId(), user.getOrganization().getName(), roleCodes);
    }


    /// 조직관리자의 직원 생성.
    @Transactional
    public UserRes.CreateUserDto createUser(Long orgId, UserReq.CreateUserDto reqDto) {
        // 유저의 Id중복체크.
        userRepository.findByLoginId(reqDto.loginId()).ifPresent(u -> {
            throw new ApiException(ErrorCode.CONFLICT, "이미 존재하는 ID입니다");
        });

        // 조직 찾기.
        Organization org = organizationRepository.findById(orgId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "존재하지 않는 조직입니다"));

        // 유저 생성.
        User user = User.builder()
                .loginId(reqDto.loginId())
                .encodedPassword(passwordEncoder.encode(reqDto.password()))
                .organization(org)
                .name(reqDto.name())
                .build();

        userRepository.save(user);

        // 관리자가 등록한 권한들을 조회후 UserRole 생성.
        for (RoleCode rc : reqDto.roleCodes()) {
            Role role = roleRepository.findByRoleCode(rc);
            userRoleRepository.save(new UserRole(user, role));
        }

        return new UserRes.CreateUserDto(user.getId(), user.getName(), user.getLoginId(), org.getId(), org.getName(), reqDto.roleCodes());
    }


    /// 사용자 계정 활성화 및 비활성화 (관리자 전용)
    @Transactional
    public void changeStatus(JwtPrincipal jwtPrincipal, Long userId, UserReq.ChangeStatus statusDto) {
        Organization org = organizationRepository.findWithLockById(jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 진행 중인 로그인·재발급이 끝난 뒤 해당 계정의 모든 토큰을 폐기한다.
        User user = userRepository.findWithLockByIdAndOrganizationId(userId, org.getId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));

        if (user.getStatus() == statusDto.status()) return; // 현재 상태와 변경하려는 상태가 같으면 그냥 종료.

        if (statusDto.status() == UserStatus.INACTIVE) {
            List<RoleCode> roleCodes = userRoleRepository.findRoleCodesByUserId(user.getId());
            int admins = userRoleRepository.countActiveAdmins(org.getId());

            // 현재 유저가 관리자권한을 포함하고있다면 마지막 남은 관리자인지 확인해야함.
            if (roleCodes.contains(RoleCode.ORG_ADMIN)) {
                if (admins <= 1) {
                    throw new ApiException(ErrorCode.CONFLICT, "마지막 조직 관리자의 관리자 역할은 해제할 수 없습니다.");
                }
            }
            refreshTokenRepository.deleteByUserId(user.getId()); // 마지막 관리자가 아니라면 토큰삭제 가능.
        }
        user.changeStatus(statusDto.status());
    }


    /// 사용자 역할 변경(관리자 전용)
    @Transactional
    public void changeRoles(JwtPrincipal jwtPrincipal, Long userId, UserReq.ChangeRolesDto roleCodesDto) {
        Set<RoleCode> roleCodeSet = new HashSet<>(roleCodesDto.roleCodes());

        if (roleCodeSet.size() != roleCodesDto.roleCodes().size()) {
            throw new ApiException(ErrorCode.DUPLICATE_REQUEST, "요청 역할 중 중복역할이 있습니다");
        }

        Organization org = organizationRepository.findWithLockById(jwtPrincipal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        User user = userRepository.findWithLockByIdAndOrganizationId(userId, org.getId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));

        Set<RoleCode> currentRoleCode = new HashSet<>(userRoleRepository.findRoleCodesByUserId(user.getId()));

        if (currentRoleCode.equals(roleCodeSet)) return; // 변경하려는 역할들이 기존과 서로 같으면 그냥 종료.

        // 변경될 사용자가 활성관리자이면서 마지막 남은 관리자이고 변경할 역할에 관리자역할이 없다면 방어.
        if (user.getStatus() == UserStatus.ACTIVE && currentRoleCode.contains(RoleCode.ORG_ADMIN) &&
                !roleCodeSet.contains(RoleCode.ORG_ADMIN) && userRoleRepository.countActiveAdmins(org.getId()) <= 1) {
            throw new ApiException(ErrorCode.CONFLICT, "마지막 조직 관리자의 관리자 역할은 해제할 수 없습니다.");
        }
        userRoleRepository.deleteByUserId(user.getId());

        for (RoleCode r : roleCodeSet) {
            Role role = roleRepository.findByRoleCode(r);
            if (role == null) throw new ApiException(ErrorCode.NOT_FOUND, "존재하지 않는 역할입니다");
            userRoleRepository.save(new UserRole(user, role));
        }
    }


    /// 사용자 조회.
    public Page<UserRes.SearchUser> searchUser(JwtPrincipal jwtPrincipal , String keyword , UserStatus status ,
                                               RoleCode roleCode , Pageable pageable) {
        if(pageable.getSort().isUnsorted()) {
            pageable = PageRequest.of(pageable.getPageNumber() , pageable.getPageSize() ,
                    Sort.by(Sort.Direction.ASC , "id"));
        }

        Page<User> users = userRepository.findAllByKeyword(jwtPrincipal.organizationId() , keyword , status ,
                roleCode , pageable);

        if(users.isEmpty()) return new PageImpl<>(List.of() , pageable , users.getTotalElements());

        List<Long> userIds = users.getContent().stream().map(User::getId).toList();
        List<UserRole> userRoles = userRoleRepository.findAllByUserId(userIds);

        var roleCodesByUserId = userRoles.stream()
                .collect(Collectors.groupingBy(ur -> ur.getUser().getId() ,
                        Collectors.mapping(ur -> ur.getRole().getRoleCode() ,
                                Collectors.toList()
                        )));

        return users.map(u ->
                UserRes.SearchUser.of(u , roleCodesByUserId.getOrDefault(u.getId() , List.of())));
    }
}
