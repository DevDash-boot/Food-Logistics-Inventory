package com.foodlogistics.common.exception;

import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.constraints.Min;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 실제 애플리케이션 설정에서 화면용 에러 템플릿과 검증 메시지 언어 고정이 동작하는지 확인한다.
// MockMvc는 서블릿 컨테이너의 /error 전달을 하지 않으므로, 에러 화면은 /error를 직접 호출해 확인한다.
// 공개 경로가 아닌 주소는 인증이 필요하므로 로그인한 사용자로 호출한다.
@SpringBootTest
@AutoConfigureMockMvc
@Import(ErrorPageAndLocaleTest.LocaleTestController.class)
class ErrorPageAndLocaleTest {

    private static final String STATUS_CODE = "jakarta.servlet.error.status_code";
    private static final String REQUEST_URI = "jakarta.servlet.error.request_uri";

    @Autowired
    MockMvc mockMvc;

    @Test
    void 화면_404는_에러_화면_템플릿으로_보여_준다() throws Exception {
        mockMvc.perform(get("/error").with(user("tester"))
                        .requestAttr(STATUS_CODE, 404)
                        .requestAttr(REQUEST_URI, "/no-such-page")
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("페이지를 찾을 수 없습니다")));
    }

    @Test
    void 화면_500은_서버_오류_화면_템플릿으로_보여_준다() throws Exception {
        mockMvc.perform(get("/error").with(user("tester"))
                        .requestAttr(STATUS_CODE, 500)
                        .requestAttr(REQUEST_URI, "/inbound")
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(containsString("서버 오류가 발생했습니다")));
    }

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
