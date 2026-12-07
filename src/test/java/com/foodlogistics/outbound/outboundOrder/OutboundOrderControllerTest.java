package com.foodlogistics.outbound.outboundOrder;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 출고 요청 API의 상태 코드와 공통 응답·에러 형식이 API 명세와 맞는지 확인한다.
// 로그인 연동(#13) 전이라 SecurityConfig가 모든 요청을 허용하고, 조직은 Controller의 임시 ID를 쓴다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OutboundOrderControllerTest {

    private static final String BASE = "/api/outbound-orders";

    @Autowired
    MockMvc mockMvc;

    private String createBody(int quantity) {
        return """
                {
                  "requestedDate": "2026-12-10T09:00:00",
                  "lines": [ { "productId": 1, "requestedQuantity": %d } ]
                }
                """.formatted(quantity);
    }

    // 등록하고 응답 본문을 돌려준다
    private String createOrder(int quantity) throws Exception {
        return mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(quantity)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private long idOf(String body) {
        return ((Number) JsonPath.read(body, "$.data.id")).longValue();
    }

    private long lineIdOf(String body) {
        return ((Number) JsonPath.read(body, "$.data.lines[0].id")).longValue();
    }

    // ---------- 등록 ----------

    @Test
    void 등록하면_201과_공통_성공_형식으로_응답한다() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(20)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.requestedDate").value("2026-12-10T09:00:00"))
                .andExpect(jsonPath("$.data.lines[0].productId").value(1))
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity").value(20))
                // 가용 수량은 상세에서만 채우므로 등록 응답에는 없다
                .andExpect(jsonPath("$.data.lines[0].availableQuantity").doesNotExist())
                .andExpect(jsonPath("$.message").value("성공"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void 상품이_없으면_400_VALIDATION_FAILED() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "requestedDate": "2026-12-10T09:00:00", "lines": [] }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("lines")));
    }

    @Test
    void 요청_수량이_0이면_400_VALIDATION_FAILED와_목록_요소_필드명을_준다() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(0)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("lines[0].requestedQuantity")));
    }

    // ---------- 조회 ----------

    @Test
    void 상세는_200과_라인별_가용_수량을_준다() throws Exception {
        long id = idOf(createOrder(20));

        mockMvc.perform(get(BASE + "/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.lines[0].availableQuantity").isNumber());
    }

    @Test
    void 없는_요청_상세는_404_NOT_FOUND() throws Exception {
        mockMvc.perform(get(BASE + "/{id}", 999_999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 목록은_공통_페이징_형식으로_응답한다() throws Exception {
        createOrder(20);

        mockMvc.perform(get(BASE).param("status", "REQUESTED").param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isArray())
                .andExpect(jsonPath("$.data.content[0].status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").isNumber());
    }

    // ---------- 수량 수정 ----------

    @Test
    void 수량_수정은_200과_수정된_요청을_준다() throws Exception {
        String created = createOrder(20);

        mockMvc.perform(patch(BASE + "/{id}/lines/{lineId}", idOf(created), lineIdOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "requestedQuantity": 30 }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity").value(30));
    }

    @Test
    void 수정_수량이_0이면_400_VALIDATION_FAILED() throws Exception {
        String created = createOrder(20);

        mockMvc.perform(patch(BASE + "/{id}/lines/{lineId}", idOf(created), lineIdOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "requestedQuantity": 0 }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    // ---------- 취소 ----------

    @Test
    void 취소는_200이고_다시_취소하면_409_INVALID_STATE() throws Exception {
        long id = idOf(createOrder(20));

        mockMvc.perform(post(BASE + "/{id}/cancel", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        mockMvc.perform(post(BASE + "/{id}/cancel", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    // ---------- 재고 확인 ----------

    @Test
    void 재고_확인은_200과_라인별_가용_수량과_부족분을_준다() throws Exception {
        // 임시 재고 구현은 모든 상품을 100개로 본다. 요청 20개는 충분하다.
        long id = idOf(createOrder(20));

        mockMvc.perform(get(BASE + "/{id}/stock-check", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.allAvailable").value(true))
                .andExpect(jsonPath("$.data.lines[0].productId").value(1))
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity").value(20))
                .andExpect(jsonPath("$.data.lines[0].availableQuantity").value(100))
                .andExpect(jsonPath("$.data.lines[0].shortage").value(0));
    }

    @Test
    void 가용_수량보다_많이_요청하면_부족분을_계산하고_allAvailable은_false다() throws Exception {
        // 요청 150개, 가용 100개 → 부족 50개
        long id = idOf(createOrder(150));

        mockMvc.perform(get(BASE + "/{id}/stock-check", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allAvailable").value(false))
                .andExpect(jsonPath("$.data.lines[0].availableQuantity").value(100))
                .andExpect(jsonPath("$.data.lines[0].shortage").value(50));
    }

    @Test
    void 재고_확인은_요청_상태를_바꾸지_않는다() throws Exception {
        long id = idOf(createOrder(150));

        mockMvc.perform(get(BASE + "/{id}/stock-check", id)).andExpect(status().isOk());

        mockMvc.perform(get(BASE + "/{id}", id))
                .andExpect(jsonPath("$.data.status").value("WAITING_STOCK"));
    }

    @Test
    void 취소된_요청도_재고_확인은_200으로_조회된다() throws Exception {
        long id = idOf(createOrder(20));
        mockMvc.perform(post(BASE + "/{id}/cancel", id)).andExpect(status().isOk());

        mockMvc.perform(get(BASE + "/{id}/stock-check", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id));
    }

    @Test
    void 없는_요청의_재고_확인은_404_NOT_FOUND() throws Exception {
        mockMvc.perform(get(BASE + "/{id}/stock-check", 999_999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
