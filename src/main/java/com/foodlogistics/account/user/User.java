package com.foodlogistics.account.user;

import com.foodlogistics.account.organization.Organization;
import jakarta.persistence.*;
import java.time.Duration;
import java.time.Instant;
import org.hibernate.annotations.DynamicUpdate;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@Table(name = "user_tb")
@DynamicUpdate
@NoArgsConstructor
public class User {
    // 직원의 계정 비활성화 및 역할 변경 시 입력할 관리자 비밀번호 실패 제한 횟수와 잠금 시간(15분)
    static final int LOGIN_FAILURE_LIMIT = 5;
    private static final Duration LOGIN_LOCK_DURATION = Duration.ofMinutes(15);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false , unique = true , length = 255)
    private String loginId;

    @Column(nullable = false)
    private String password;

    @Column(nullable = false)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    private Organization organization;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserStatus status;

    @Column(nullable = false)
    private int failedLoginCount;

    private Instant loginLockedUntil;

    public User(Long id, String loginId, String password, String name, Organization organization, UserStatus status) {
        this(loginId, password, name, organization);
        this.id = id;
        this.status = status;
    }

    public boolean isLoginLocked(Instant now) {
        return loginLockedUntil != null && now.isBefore(loginLockedUntil);
    }

    public void recordLoginFailure(Instant now) {
        if (isLoginLocked(now)) return;
        if (loginLockedUntil != null) resetLoginFailures();
        if (++failedLoginCount >= LOGIN_FAILURE_LIMIT) {
            loginLockedUntil = now.plus(LOGIN_LOCK_DURATION);
        }
    }

    public void resetLoginFailures() {
        failedLoginCount = 0;
        loginLockedUntil = null;
    }

    @Builder
    public User(String loginId , String encodedPassword , String name , Organization organization) {
        this.loginId = loginId;
        this.password = encodedPassword;
        this.name = name;
        this.organization = organization;
        this.status = UserStatus.ACTIVE;
    }

    public void changeStatus(UserStatus status) {this.status = status;}
}
