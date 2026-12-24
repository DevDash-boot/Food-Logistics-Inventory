package com.foodlogistics.account.auth;

import com.foodlogistics.account.user.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Getter
@Table(name = "refresh_token_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JoinColumn(nullable = false)
    @ManyToOne(fetch = FetchType.LAZY , optional = false)
    private User user;

    @Column(length = 36 , nullable = false , unique = true)
    private String token;

    @Column(nullable = false)
    private Instant expiredAt;

    @Builder
    public RefreshToken(String token , User user , Instant expiredAt){
        this.token = token;
        this.user = user;
        this.expiredAt = expiredAt;
    }

    public boolean isExpired() {return !this.expiredAt.isAfter(Instant.now());}
}