package com.foodlogistics.common.exception;

import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.constraints.Min;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 실제 애플리케이션 설정에서 검증 메시지 언어 고정이 동작하는지 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
@Import(ValidationLocaleTest.LocaleTestController.class)
class ValidationLocaleTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    @WithMockUser
    void 영어_Accept_Language로_요청해도_검증_메시지는_한국어로_응답한다() throws Exception {
        mockMvc.perform(get("/api/test/locale").with(user("tester"))
                        .param("size", "0")
                        .header("Accept-Language", "en-US"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].reason").value(containsString("이상이어야")));
    }

    @RestController
    static class LocaleTestController {

        @GetMapping("/api/test/locale")
        ResponseEntity<ApiResponse<Integer>> locale(@RequestParam @Min(1) int size) {
            return ApiResponse.ok(size);
        }
    }
}
