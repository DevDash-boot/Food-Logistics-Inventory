package com.foodlogistics.account.auth;

import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserRoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, noRollbackFor = UsernameNotFoundException.class)
public class LoginUserService implements UserDetailsService {
    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;

    // 로그인 인증 진행할 때 DaoProvider가 이 메서드를 실행하여 검증.
    @Override
    // 스프링 시큐리티 인증과정중 발생한 예외는 스프링 시큐리티가 제공해주는 예외 사용.
    public UserDetails loadUserByUsername(String loginId) throws UsernameNotFoundException {
        User user = userRepository.findByLoginId(loginId)
                .orElseThrow(() -> new UsernameNotFoundException("사용자를 찾을 수 없습니다"));

        List<RoleCode> roleCodes = userRoleRepository.findRoleCodesByUserId(user.getId());

        return new LoginUser(user, roleCodes);
    }
}
