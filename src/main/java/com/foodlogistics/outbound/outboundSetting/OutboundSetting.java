package com.foodlogistics.outbound.outboundSetting;

import com.foodlogistics.account.organization.Organization;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.time.LocalTime;

@Entity
@Getter
@Table(name = "outbound_setting_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboundSetting {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, unique = true)
    private Organization organization;

    @Column(nullable = false)
    private LocalTime cutoffTime;   // 당일 출고 마감 시각

    @Column(nullable = false)
    private LocalDateTime updatedAt;    // 마지막 변경 일시

    @Column(nullable = false)
    private Long updatedBy;     // 마지막 변경 사용자 ID

    private OutboundSetting(Organization organization) {
        this.organization = organization;
    }

    public static OutboundSetting create(Organization organization, LocalTime cutoffTime,
                                         Long userId, LocalDateTime now) {
        OutboundSetting setting = new OutboundSetting(organization);
        setting.changeCutoff(cutoffTime, userId, now);
        return setting;
    }

    public void changeCutoff(LocalTime cutoffTime, Long userId, LocalDateTime now) {
        this.cutoffTime = cutoffTime;
        this.updatedBy = userId;
        this.updatedAt = now;
    }
}
