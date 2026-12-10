package com.foodlogistics.common.exception;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 실제 애플리케이션 컨텍스트에서 없는 경로가 공통 에러 형식(404 NOT_FOUND)으로 내려가는지 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
class NotFoundPathResponseTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    @WithMockUser
    void 없는_경로는_404_NOT_FOUND_공통_형식으로_응답한다() throws Exception {
        mockMvc.perform(get("/api/no-such-path").with(user("tester")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value(ErrorCode.NOT_FOUND.getMessage()))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.errors").isEmpty());
    }
}
