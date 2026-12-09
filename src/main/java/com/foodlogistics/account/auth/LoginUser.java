package com.foodlogistics.account.auth;

import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/// LoginUser는  DB에 저장하는게 아닌 스프링 시큐리티의 인증 | 인가에 사용하므로 @Entity 안함.
/// DAO인증 기반에 적합한 UserDetails , UserDetailService 사용.
public class LoginUser implements UserDetails , CredentialsContainer {
    private Long userId;
    private Long organizationId;
    private String loginId;
    private String password; // DAO 방식이므로 password 필드 추가.
    private String name;
    private UserStatus status;
    private List<GrantedAuthority> authority;

    public LoginUser(User user , List<RoleCode> roleCode){
        this.userId = user.getId();
        this.organizationId = user.getOrganization().getId();
        this.loginId = user.getLoginId();
        this.password = user.getPassword();
        this.status = user.getStatus();
        this.name = user.getName();

        // 한명의 유저는 여러 권한을 가질수 있음. 스프링이 Enum타입인 code를 객체로 인식하지 못하므로
        // 권한객체(GrantedAuthority)로 생성.
        this.authority = roleCode.stream()
                .<GrantedAuthority>map(rc -> new SimpleGrantedAuthority("ROLE_" + rc.name())).toList();
    }


    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {return authority;}

    @Override
    public @Nullable String getPassword() {return password;}

    // 스프링 시큐리티가 로그인 확인할때 사용할 로그인 식별자(username).
    @Override
    public String getUsername() {return loginId;}

    public String getName(){return name;}

    public String getLoginId() {return loginId;}

    public Long getUserId() {return userId;}

    public Long getOrganizationId() {return organizationId;}

    @Override
    public boolean isAccountNonExpired() {return true;}

    @Override
    public boolean isAccountNonLocked() {return true;}

    @Override
    public boolean isCredentialsNonExpired() {return true;}

    @Override
    public boolean isEnabled() {return this.status == UserStatus.ACTIVE;}

    @Override
    public void eraseCredentials() {this.password = null;}
}
