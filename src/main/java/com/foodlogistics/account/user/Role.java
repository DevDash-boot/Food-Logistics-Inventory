package com.foodlogistics.account.user;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "role_tb")
@AllArgsConstructor
@NoArgsConstructor
// TODO 초기 기본 데이터로 {id 1 : 조직관리자 , id 2 : 입고관리자 , id 3 : 출고관리자 ....} 넣어주고 실행해야함.
public class Role {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false , unique = true)
    private RoleCode roleCode;

    public Role(RoleCode roleCode){this.roleCode = roleCode;}
}
