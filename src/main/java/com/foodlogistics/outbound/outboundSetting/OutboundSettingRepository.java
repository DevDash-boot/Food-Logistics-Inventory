package com.foodlogistics.outbound.outboundSetting;


import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OutboundSettingRepository extends JpaRepository<OutboundSetting, Long> {
    Optional<OutboundSetting> findByOrganizationId(Long organizationId);
}
