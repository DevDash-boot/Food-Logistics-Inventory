package com.foodlogistics.account.user;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;


/// Role은 사용자의 특정행위로 인해 생성되거나 저장되는 테이블이 아니라
@Component
@RequiredArgsConstructor
public class RoleDataInitializer implements ApplicationRunner {
    private final RoleRepository roleRepository;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        for(RoleCode rc : RoleCode.values()) {
            if(roleRepository.findByRoleCode(rc) == null) { // DB에 저장되어있는 rc행이 없다면 생성.
                roleRepository.save(new Role(rc));
            }
        }
    }
}
