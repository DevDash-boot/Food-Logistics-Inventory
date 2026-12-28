package com.foodlogistics.common.audit;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "audit_log_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private String action;

    @Column(nullable = false)
    private String targetType;

    @Column(nullable = false)
    private Long targetId;

    @Column(nullable = false)
    private String changeSummary;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    private AuditLog(
            Organization organization,
            User user,
            String action,
            String targetType,
            Long targetId,
            String changeSummary,
            LocalDateTime createdAt) {

        this.organization = organization;
        this.user = user;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.changeSummary = changeSummary;
        this.createdAt = createdAt;
    }

    public static AuditLog create(
            Organization organization,
            User user,
            String action,
            String targetType,
            Long targetId,
            String changeSummary,
            LocalDateTime createdAt
    ) {
        if (organization == null || user == null || createdAt == null) {
            throw new IllegalArgumentException("조직, 사용자, 기록 시간은 필수입니다");
        }
        if (action == null || action.isBlank()) {
            throw new IllegalArgumentException("행위는 필수입니다");
        }
        if (targetType == null || targetType.isBlank() || targetId == null) {
            throw new IllegalArgumentException("대상 정보는 필수입니다");
        }
        if (changeSummary == null || changeSummary.isBlank()) {
            throw new IllegalArgumentException("변경 요약은 필수입니다");
        }

        // 감사 요약은 DB 컬럼 길이인 255자를 넘지 않도록 제한한다.
        String safeSummary = changeSummary.codePointCount(0, changeSummary.length()) > 255
                ? changeSummary.substring(0, changeSummary.offsetByCodePoints(0, 255))
                : changeSummary;

        return new AuditLog(
                organization,
                user,
                action,
                targetType,
                targetId,
                safeSummary,
                createdAt
        );
    }

}
