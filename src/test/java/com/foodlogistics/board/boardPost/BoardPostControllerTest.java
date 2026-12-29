package com.foodlogistics.board.boardPost;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.board.boardComment.BoardCommentRepository;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 공지사항·인수인계 게시판 API의 상태 코드, 권한, 조직 범위를 확인한다. (#124)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BoardPostControllerTest {

    private static final String NOTICES = "/api/notices";
    private static final String HANDOVERS = "/api/handovers";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    BoardPostRepository boardPostRepository;

    @Autowired
    BoardCommentRepository boardCommentRepository;

    @Autowired
    UserRepository userRepository;

    @Autowired
    AuditLogRepository auditLogRepository;

    @Autowired
    EntityManager entityManager;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    OutboundOrderRepository outboundOrderRepository;

    @Autowired
    Clock outboundClock;

    private Organization organization;

    // 감사 로그가 사용자를 DB에서 확인하므로 실제 사용자를 만든다.
    private long adminId;
    private long writerId;
    private long otherStaffId;

    @BeforeEach
    void setUp() {
        organization = saveOrganization("게시판 테스트 조직");
        adminId = saveUser("board-admin");
        writerId = saveUser("board-writer");
        otherStaffId = saveUser("board-other-staff");
        loginAdmin();
    }

    private long saveUser(String loginId) {
        return userRepository.save(User.builder()
                .loginId(loginId)
                .encodedPassword("encoded-password")
                .name(loginId)
                .organization(organization)
                .build()).getId();
    }

    private Organization saveOrganization(String name) {
        return organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, name));
    }

    private void login(Organization target, long userId, String authority) {
        JwtPrincipal principal = new JwtPrincipal(userId, target.getId(), "board-tester-" + userId,
                List.of(new SimpleGrantedAuthority(authority)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    private void loginAdmin() {
        login(organization, adminId, "ROLE_ORG_ADMIN");
    }

    private void loginStaff(long userId) {
        login(organization, userId, "ROLE_INBOUND_STAFF");
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        return mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static long idOf(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.data.id")).longValue();
    }

    private static String noticeJson(String title, String content, boolean pinned) {
        return """
                { "title": "%s", "content": "%s", "pinned": %s }
                """.formatted(title, content, pinned);
    }

    private static String handoverJson(String category, String title, String content) {
        return """
                { "category": "%s", "title": "%s", "content": "%s" }
                """.formatted(category, title, content);
    }

    private long createNotice(String title, boolean pinned) throws Exception {
        ResultActions result = send(post(NOTICES), noticeJson(title, "본문", pinned));
        result.andExpect(status().isCreated());
        return idOf(result);
    }

    private long createHandover(String category, String title) throws Exception {
        ResultActions result = send(post(HANDOVERS), handoverJson(category, title, "본문"));
        result.andExpect(status().isCreated());
        return idOf(result);
    }

    // 출고 요청 번호를 함께 보내는 인수인계 본문, 번호가 null이면 필드를 보내지 않는다.
    private static String handoverLinkJson(String category, String title, Long outboundOrderId) {
        String order = outboundOrderId == null ? "" : ", \"outboundOrderId\": " + outboundOrderId;
        return "{ \"category\": \"%s\", \"title\": \"%s\", \"content\": \"본문\"%s }"
                .formatted(category, title, order);
    }

    // 조직마다 출고처 하나와 출고 요청 하나를 만든다.
    private long saveOutboundOrder(Organization target) {
        Customer customer = customerRepository.save(Customer.create(target, "BOARD-C", "게시판 테스트 출고처", null));
        return outboundOrderRepository
                .save(OutboundOrder.create(target, customer, LocalDateTime.now(outboundClock))).getId();
    }

    // 공지는 관리자만 쓸 수 있어 관리자로 바꿔 만든다.
    private long createNoticeAsAdmin(String title) throws Exception {
        loginAdmin();
        return createNotice(title, false);
    }

    // 작성 시각은 서버가 정해서 API로 못 바꾸므로 DB 값을 직접 days일 전으로 돌린다.
    private void backdate(long postId, int days) {
        entityManager.flush();
        entityManager.createNativeQuery("update board_post_tb set created_at = ? where id = ?")
                .setParameter(1, LocalDateTime.now(outboundClock).minusDays(days).minusMinutes(1))
                .setParameter(2, postId)
                .executeUpdate();
        entityManager.clear();
    }

    private long createComment(long postId, String content) throws Exception {
        ResultActions result = send(post(HANDOVERS + "/{id}/comments", postId),
                "{ \"content\": \"%s\" }".formatted(content));
        result.andExpect(status().isCreated());
        return idOf(result);
    }

    // ---------- 공지사항 ----------

    @Test
    void 관리자가_공지를_작성하면_201과_상세를_돌려준다() throws Exception {
        send(post(NOTICES), noticeJson("휴무 안내", "성탄절 휴무", true))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.title").value("휴무 안내"))
                .andExpect(jsonPath("$.data.content").value("성탄절 휴무"))
                .andExpect(jsonPath("$.data.writerId").value((int) adminId))
                .andExpect(jsonPath("$.data.pinned").value(true))
                .andExpect(jsonPath("$.data.category").doesNotExist())
                .andExpect(jsonPath("$.data.status").doesNotExist())
                .andExpect(jsonPath("$.data.createdAt").exists())
                .andExpect(jsonPath("$.data.comments").value(empty()));
    }

    @Test
    void 공지_대상_파트를_저장하고_보내지_않으면_전체가_된다() throws Exception {
        long id = idOf(send(post(NOTICES), """
                {"title":"출고 안내","content":"본문","category":"OUTBOUND"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.category").value("OUTBOUND")));

        send(patch(NOTICES + "/" + id), noticeJson("출고 안내", "본문", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.category").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void 고정_여부를_보내지_않으면_false다() throws Exception {
        send(post(NOTICES), "{ \"title\": \"제목\", \"content\": \"본문\" }")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.pinned").value(false));
    }

    @Test
    void 공지를_수정하고_삭제한다() throws Exception {
        long id = createNotice("처음 제목", false);

        send(patch(NOTICES + "/{id}", id), noticeJson("바꾼 제목", "바꾼 본문", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("바꾼 제목"))
                .andExpect(jsonPath("$.data.content").value("바꾼 본문"))
                .andExpect(jsonPath("$.data.pinned").value(true));

        mockMvc.perform(delete(NOTICES + "/{id}", id)).andExpect(status().isOk());
        mockMvc.perform(get(NOTICES + "/{id}", id)).andExpect(status().isNotFound());
    }

    @Test
    void 공지_수정에서_고정_여부를_빠뜨리면_400이다() throws Exception {
        long id = createNotice("고정 공지", true);

        send(patch(NOTICES + "/{id}", id), "{ \"title\": \"제목\", \"content\": \"본문\" }")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("pinned")));
    }

    @Test
    void 일반_직원은_공지를_읽을_수_있지만_쓰기는_403이다() throws Exception {
        long id = createNotice("공지", false);
        loginStaff(writerId);

        mockMvc.perform(get(NOTICES + "/{id}", id)).andExpect(status().isOk());
        send(post(NOTICES), noticeJson("직원 공지", "본문", false))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        send(patch(NOTICES + "/{id}", id), noticeJson("수정", "본문", false))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(NOTICES + "/{id}", id)).andExpect(status().isForbidden());
    }

    @Test
    void 고정_공지만_따로_조회한다() throws Exception {
        createNotice("일반 공지", false);
        createNotice("고정 공지", true);

        mockMvc.perform(get(NOTICES + "/pinned"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].title").value(contains("고정 공지")));
    }

    // 노출 기간을 함께 보내는 공지 본문, 날짜가 null이면 필드를 보내지 않는다.
    private static String periodNoticeJson(String title, LocalDate start, LocalDate end) {
        String period = (start == null ? "" : ", \"displayStartDate\": \"" + start + "\"")
                + (end == null ? "" : ", \"displayEndDate\": \"" + end + "\"");
        return "{ \"title\": \"%s\", \"content\": \"본문\", \"pinned\": true%s }".formatted(title, period);
    }

    private LocalDate today() {
        return LocalDate.now(outboundClock);
    }

    @Test
    void 공지에_노출_기간을_붙이면_응답_상세_목록에_담긴다() throws Exception {
        LocalDate start = today().minusDays(1);
        LocalDate end = today().plusDays(5);

        ResultActions created = send(post(NOTICES), periodNoticeJson("기간 공지", start, end));
        created.andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.displayStartDate").value(start.toString()))
                .andExpect(jsonPath("$.data.displayEndDate").value(end.toString()));
        long id = idOf(created);

        mockMvc.perform(get(NOTICES + "/{id}", id))
                .andExpect(jsonPath("$.data.displayEndDate").value(end.toString()));
        mockMvc.perform(get(NOTICES))
                .andExpect(jsonPath("$.data.content[0].displayStartDate").value(start.toString()));
    }

    @Test
    void 고정_공지는_오늘이_노출_기간_안일_때만_나온다() throws Exception {
        send(post(NOTICES), periodNoticeJson("제한 없음", null, null)).andExpect(status().isCreated());
        send(post(NOTICES), periodNoticeJson("진행 중", today().minusDays(2), today().plusDays(2)))
                .andExpect(status().isCreated());
        send(post(NOTICES), periodNoticeJson("오늘 시작", today(), null)).andExpect(status().isCreated());
        send(post(NOTICES), periodNoticeJson("오늘 종료", null, today())).andExpect(status().isCreated());
        send(post(NOTICES), periodNoticeJson("아직 전", today().plusDays(1), today().plusDays(3)))
                .andExpect(status().isCreated());
        send(post(NOTICES), periodNoticeJson("이미 지남", today().minusDays(3), today().minusDays(1)))
                .andExpect(status().isCreated());

        mockMvc.perform(get(NOTICES + "/pinned"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[*].title",
                        containsInAnyOrder("제한 없음", "진행 중", "오늘 시작", "오늘 종료")));
        // 기간 밖 공지도 목록과 상세에서는 그대로 보인다.
        mockMvc.perform(get(NOTICES))
                .andExpect(jsonPath("$.data.totalElements").value(6));
    }

    @Test
    void 종료일이_시작일보다_빠르면_400이고_같은_날은_허용한다() throws Exception {
        send(post(NOTICES), periodNoticeJson("거꾸로", today().plusDays(2), today()))
                .andExpect(status().isBadRequest());
        send(post(NOTICES), periodNoticeJson("하루짜리", today(), today()))
                .andExpect(status().isCreated());
        long id = createNotice("수정 대상", true);
        send(patch(NOTICES + "/{id}", id), periodNoticeJson("수정 대상", today().plusDays(2), today()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(NOTICES))
                .andExpect(jsonPath("$.data.totalElements").value(2));
    }

    @Test
    void 공지_수정으로_기간을_바꾸고_보내지_않으면_기간이_지워진다() throws Exception {
        long id = idOf(send(post(NOTICES), periodNoticeJson("기간 공지", today().plusDays(1), today().plusDays(2)))
                .andExpect(status().isCreated()));
        mockMvc.perform(get(NOTICES + "/pinned")).andExpect(jsonPath("$.data.length()").value(0));

        send(patch(NOTICES + "/{id}", id), periodNoticeJson("기간 공지", today().minusDays(1), today().plusDays(1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayEndDate").value(today().plusDays(1).toString()));
        mockMvc.perform(get(NOTICES + "/pinned")).andExpect(jsonPath("$.data.length()").value(1));

        send(patch(NOTICES + "/{id}", id), periodNoticeJson("기간 공지", null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayStartDate").doesNotExist())
                .andExpect(jsonPath("$.data.displayEndDate").doesNotExist());
    }

    @Test
    void 인수인계_응답에는_노출_기간이_없다() throws Exception {
        loginStaff(writerId);
        send(post(HANDOVERS), handoverLinkJson("INBOUND", "입고 인계", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.displayStartDate").doesNotExist())
                .andExpect(jsonPath("$.data.displayEndDate").doesNotExist());
    }

    @Test
    void 공지_목록은_제목으로_검색하고_본문을_빼고_페이징한다() throws Exception {
        createNotice("냉동창고 점검", false);
        createNotice("작업화 지급", false);
        createHandover("INBOUND", "냉동창고 인계");

        mockMvc.perform(get(NOTICES).param("keyword", "냉동"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].title").value(contains("냉동창고 점검")))
                .andExpect(jsonPath("$.data.content[0].content").doesNotExist())
                .andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(get(NOTICES).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2));
        mockMvc.perform(get(NOTICES).param("sort", "title"))
                .andExpect(status().isBadRequest());
    }

    // ---------- 입력값 ----------

    @Test
    void 빈_제목과_길이_초과는_400이다() throws Exception {
        send(post(NOTICES), noticeJson(" ", "본문", false))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("title")));
        send(post(NOTICES), noticeJson("가".repeat(200), "나".repeat(10000), false))
                .andExpect(status().isCreated());
        send(post(NOTICES), noticeJson("가".repeat(201), "본문", false))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("title")));
        send(post(HANDOVERS), handoverJson("INBOUND", "제목", "나".repeat(10001)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("content")));
    }

    @Test
    void 인수인계에_분류가_없으면_400이다() throws Exception {
        send(post(HANDOVERS), "{ \"title\": \"제목\", \"content\": \"본문\" }")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("category")));
    }

    // ---------- 인수인계 ----------

    @Test
    void 일반_직원이_작성한_인수인계는_OPEN으로_시작한다() throws Exception {
        loginStaff(writerId);

        send(post(HANDOVERS), handoverJson("INVENTORY", "재고 확인 요청", "A-01 선반"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.category").value("INVENTORY"))
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andExpect(jsonPath("$.data.writerId").value((int) writerId))
                .andExpect(jsonPath("$.data.pinned").value(false));
    }

    @Test
    void 목록과_상세와_댓글에_작성자_이름이_담긴다() throws Exception {
        loginStaff(writerId);
        long id = createHandover("INVENTORY", "이름 확인");
        loginStaff(otherStaffId);
        send(post(HANDOVERS + "/{id}/comments", id), "{ \"content\": \"확인했습니다\" }")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.writerName").value("board-other-staff"));

        mockMvc.perform(get(HANDOVERS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].writerName").value("board-writer"));
        mockMvc.perform(get(HANDOVERS + "/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.writerName").value("board-writer"))
                .andExpect(jsonPath("$.data.comments[0].writerName").value("board-other-staff"));
    }

    @Test
    void 분류_상태_작성자로_거른다() throws Exception {
        loginStaff(writerId);
        long inbound = createHandover("INBOUND", "입고 인계");
        loginStaff(otherStaffId);
        createHandover("OUTBOUND", "출고 인계");
        send(patch(HANDOVERS + "/{id}/status", inbound), "{ \"status\": \"DONE\" }")
                .andExpect(status().isOk());

        mockMvc.perform(get(HANDOVERS).param("category", "OUTBOUND"))
                .andExpect(jsonPath("$.data.content[*].title").value(contains("출고 인계")));
        mockMvc.perform(get(HANDOVERS).param("status", "DONE"))
                .andExpect(jsonPath("$.data.content[*].title").value(contains("입고 인계")));
        mockMvc.perform(get(HANDOVERS).param("writerId", String.valueOf(otherStaffId)))
                .andExpect(jsonPath("$.data.content[*].title").value(contains("출고 인계")));
        mockMvc.perform(get(HANDOVERS).param("status", "UNKNOWN"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void mine이_true면_로그인한_사용자가_쓴_인수인계만_조회한다() throws Exception {
        loginStaff(writerId);
        long mineOpen = createHandover("INBOUND", "내 미처리 인계");
        long mineDone = createHandover("INBOUND", "내 완료 인계");
        send(patch(HANDOVERS + "/{id}/status", mineDone), "{ \"status\": \"DONE\" }")
                .andExpect(status().isOk());
        loginStaff(otherStaffId);
        createHandover("OUTBOUND", "남의 인계");

        loginStaff(writerId);
        mockMvc.perform(get(HANDOVERS).param("mine", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].id").value(containsInAnyOrder((int) mineDone, (int) mineOpen)));
        // 처리 상태와 함께 쓰면 내 미처리 글만 남는다
        mockMvc.perform(get(HANDOVERS).param("mine", "true").param("status", "OPEN"))
                .andExpect(jsonPath("$.data.content[*].title").value(contains("내 미처리 인계")));
    }

    @Test
    void mine이_true면_다른_작성자의_writerId를_보내도_내_글만_조회한다() throws Exception {
        loginStaff(writerId);
        createHandover("INBOUND", "내 인계");
        loginStaff(otherStaffId);
        createHandover("OUTBOUND", "남의 인계");

        loginStaff(writerId);
        mockMvc.perform(get(HANDOVERS)
                        .param("mine", "true")
                        .param("writerId", String.valueOf(otherStaffId)))
                .andExpect(jsonPath("$.data.content[*].title").value(contains("내 인계")));
    }

    @Test
    void mine이_false이거나_없으면_모든_작성자의_글을_조회한다() throws Exception {
        loginStaff(writerId);
        createHandover("INBOUND", "내 인계");
        loginStaff(otherStaffId);
        createHandover("OUTBOUND", "남의 인계");

        loginStaff(writerId);
        mockMvc.perform(get(HANDOVERS).param("mine", "false"))
                .andExpect(jsonPath("$.data.content[*].title").value(containsInAnyOrder("내 인계", "남의 인계")));
        mockMvc.perform(get(HANDOVERS))
                .andExpect(jsonPath("$.data.content[*].title").value(containsInAnyOrder("내 인계", "남의 인계")));
    }

    @Test
    void mine이_true여도_다른_조직의_글은_보이지_않는다() throws Exception {
        loginStaff(writerId);
        createHandover("INBOUND", "내 인계");
        Organization other = saveOrganization("다른 조직");
        long otherOrgUser = userRepository.save(User.builder()
                .loginId("board-other-org")
                .encodedPassword("encoded-password")
                .name("board-other-org")
                .organization(other)
                .build()).getId();
        login(other, otherOrgUser, "ROLE_INBOUND_STAFF");

        mockMvc.perform(get(HANDOVERS).param("mine", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value(empty()));
    }

    @Test
    void staleDays를_보내면_처리_전이고_그_일수가_지난_인수인계만_조회한다() throws Exception {
        loginStaff(writerId);
        long oldOpen = createHandover("INBOUND", "오래된 미처리");
        long recentOpen = createHandover("INBOUND", "최근 미처리");
        long oldDone = createHandover("INBOUND", "오래된 완료");
        send(patch(HANDOVERS + "/{id}/status", oldDone), "{ \"status\": \"DONE\" }")
                .andExpect(status().isOk());
        backdate(oldOpen, 5);
        backdate(recentOpen, 2);
        backdate(oldDone, 5);

        mockMvc.perform(get(HANDOVERS).param("staleDays", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].title").value(contains("오래된 미처리")));
        // 경계 2일 지난 글은 staleDays=2부터 포함된다
        mockMvc.perform(get(HANDOVERS).param("staleDays", "2"))
                .andExpect(jsonPath("$.data.content[*].title").value(containsInAnyOrder("오래된 미처리", "최근 미처리")));
    }

    @Test
    void staleDays와_함께_보낸_DONE_상태는_무시하고_처리_전_글만_조회한다() throws Exception {
        loginStaff(writerId);
        long oldOpen = createHandover("INBOUND", "오래된 미처리");
        long oldDone = createHandover("INBOUND", "오래된 완료");
        send(patch(HANDOVERS + "/{id}/status", oldDone), "{ \"status\": \"DONE\" }")
                .andExpect(status().isOk());
        backdate(oldOpen, 5);
        backdate(oldDone, 5);

        mockMvc.perform(get(HANDOVERS).param("staleDays", "3").param("status", "DONE"))
                .andExpect(jsonPath("$.data.content[*].title").value(contains("오래된 미처리")));
    }

    @Test
    void staleDays가_음수면_400이고_0이면_지금까지_처리_전인_글을_모두_조회한다() throws Exception {
        loginStaff(writerId);
        createHandover("INBOUND", "방금 쓴 미처리");

        mockMvc.perform(get(HANDOVERS).param("staleDays", "-1"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(HANDOVERS).param("staleDays", "0"))
                .andExpect(jsonPath("$.data.content[*].title").value(contains("방금 쓴 미처리")));
    }

    @Test
    void staleDays는_mine_분류와_함께_쓸_수_있고_다른_조직_글은_제외한다() throws Exception {
        loginStaff(writerId);
        long mineOld = createHandover("INBOUND", "내 오래된 입고");
        long mineOldOutbound = createHandover("OUTBOUND", "내 오래된 출고");
        loginStaff(otherStaffId);
        long otherOld = createHandover("INBOUND", "남의 오래된 입고");
        backdate(mineOld, 5);
        backdate(mineOldOutbound, 5);
        backdate(otherOld, 5);

        loginStaff(writerId);
        mockMvc.perform(get(HANDOVERS).param("staleDays", "3").param("mine", "true").param("category", "INBOUND"))
                .andExpect(jsonPath("$.data.content[*].title").value(contains("내 오래된 입고")));

        Organization other = saveOrganization("다른 조직");
        long otherOrgUser = userRepository.save(User.builder()
                .loginId("board-stale-other-org")
                .encodedPassword("encoded-password")
                .name("board-stale-other-org")
                .organization(other)
                .build()).getId();
        login(other, otherOrgUser, "ROLE_INBOUND_STAFF");
        mockMvc.perform(get(HANDOVERS).param("staleDays", "3"))
                .andExpect(jsonPath("$.data.content").value(empty()));
    }

    @Test
    void 응답의_stale은_처리_전이고_기본_3일이_지난_글에만_true다() throws Exception {
        loginStaff(writerId);
        long oldOpen = createHandover("INBOUND", "오래된 미처리");
        long recentOpen = createHandover("INBOUND", "최근 미처리");
        long oldDone = createHandover("INBOUND", "오래된 완료");
        send(patch(HANDOVERS + "/{id}/status", oldDone), "{ \"status\": \"DONE\" }")
                .andExpect(status().isOk());
        backdate(oldOpen, 5);
        backdate(recentOpen, 1);
        backdate(oldDone, 5);

        mockMvc.perform(get(HANDOVERS))
                .andExpect(jsonPath("$.data.content[?(@.title=='오래된 미처리')].stale").value(contains(true)))
                .andExpect(jsonPath("$.data.content[?(@.title=='최근 미처리')].stale").value(contains(false)))
                .andExpect(jsonPath("$.data.content[?(@.title=='오래된 완료')].stale").value(contains(false)));
        mockMvc.perform(get(HANDOVERS + "/{id}", oldOpen))
                .andExpect(jsonPath("$.data.stale").value(true));
        mockMvc.perform(get(HANDOVERS + "/{id}", oldDone))
                .andExpect(jsonPath("$.data.stale").value(false));
        // staleDays를 보내면 그 일수가 표시 기준이 된다
        mockMvc.perform(get(HANDOVERS).param("staleDays", "0"))
                .andExpect(jsonPath("$.data.content[?(@.title=='최근 미처리')].stale").value(contains(true)));
    }

    @Test
    void 처리_상태는_작성자가_아니어도_바꿀_수_있고_댓글을_함께_돌려준다() throws Exception {
        loginStaff(writerId);
        long id = createHandover("QUALITY", "반품 확인");
        createComment(id, "확인하겠습니다");
        loginStaff(otherStaffId);

        send(patch(HANDOVERS + "/{id}/status", id), "{ \"status\": \"DONE\" }")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DONE"))
                .andExpect(jsonPath("$.data.comments[*].content").value(contains("확인하겠습니다")));
    }

    @Test
    void 인수인계_수정은_작성자와_관리자만_할_수_있다() throws Exception {
        loginStaff(writerId);
        long id = createHandover("INBOUND", "처음 제목");
        createComment(id, "댓글");

        loginStaff(otherStaffId);
        send(patch(HANDOVERS + "/{id}", id), handoverJson("INBOUND", "남이 수정", "본문"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(delete(HANDOVERS + "/{id}", id)).andExpect(status().isForbidden());

        loginStaff(writerId);
        send(patch(HANDOVERS + "/{id}", id), handoverJson("OUTBOUND", "작성자 수정", "본문"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("작성자 수정"))
                .andExpect(jsonPath("$.data.category").value("OUTBOUND"))
                .andExpect(jsonPath("$.data.comments[*].content").value(contains("댓글")));

        loginAdmin();
        send(patch(HANDOVERS + "/{id}", id), handoverJson("OUTBOUND", "관리자 수정", "본문"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("관리자 수정"));
    }

    @Test
    void 인수인계를_삭제하면_댓글도_함께_지워진다() throws Exception {
        loginStaff(writerId);
        long id = createHandover("INBOUND", "삭제할 글");
        createComment(id, "첫 댓글");
        createComment(id, "둘째 댓글");

        mockMvc.perform(delete(HANDOVERS + "/{id}", id)).andExpect(status().isOk());
        boardPostRepository.flush();

        mockMvc.perform(get(HANDOVERS + "/{id}", id)).andExpect(status().isNotFound());
        assertThat(boardCommentRepository.findComments(id)).isEmpty();
    }

    // ---------- 댓글 ----------

    @Test
    void 상세에는_댓글이_최신순으로_담긴다() throws Exception {
        long id = createHandover("INBOUND", "댓글 순서");
        createComment(id, "먼저");
        createComment(id, "나중");

        mockMvc.perform(get(HANDOVERS + "/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.comments[*].content").value(contains("나중", "먼저")));
    }

    @Test
    void 댓글_삭제는_작성자와_관리자만_할_수_있고_그_댓글만_지운다() throws Exception {
        loginStaff(otherStaffId);
        long id = createHandover("INBOUND", "글 작성자는 다른 직원");
        loginStaff(writerId);
        long mine = createComment(id, "내 댓글");
        long another = createComment(id, "또 다른 댓글");

        // 글 작성자라도 남의 댓글은 지울 수 없다.
        loginStaff(otherStaffId);
        mockMvc.perform(delete(HANDOVERS + "/{id}/comments/{commentId}", id, mine))
                .andExpect(status().isForbidden());

        loginStaff(writerId);
        mockMvc.perform(delete(HANDOVERS + "/{id}/comments/{commentId}", id, mine))
                .andExpect(status().isOk());
        mockMvc.perform(get(HANDOVERS + "/{id}", id))
                .andExpect(jsonPath("$.data.comments[*].content").value(contains("또 다른 댓글")));

        loginAdmin();
        mockMvc.perform(delete(HANDOVERS + "/{id}/comments/{commentId}", id, another))
                .andExpect(status().isOk());
    }

    @Test
    void 출고_분류_인수인계에_출고_요청_번호를_붙이면_응답_상세_목록에_담긴다() throws Exception {
        long order = saveOutboundOrder(organization);
        loginStaff(writerId);

        ResultActions created = send(post(HANDOVERS), handoverLinkJson("OUTBOUND", "출고 인계", order));
        created.andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.outboundOrderId").value((int) order));
        long id = idOf(created);

        mockMvc.perform(get(HANDOVERS + "/{id}", id))
                .andExpect(jsonPath("$.data.outboundOrderId").value((int) order));
        mockMvc.perform(get(HANDOVERS))
                .andExpect(jsonPath("$.data.content[0].outboundOrderId").value((int) order));
    }

    @Test
    void 출고_요청_번호를_보내지_않으면_연결이_없고_출고_분류도_번호_없이_작성된다() throws Exception {
        loginStaff(writerId);

        send(post(HANDOVERS), handoverLinkJson("OUTBOUND", "번호 없는 출고 인계", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.outboundOrderId").doesNotExist());
        send(post(HANDOVERS), handoverLinkJson("INBOUND", "입고 인계", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.outboundOrderId").doesNotExist());
    }

    @Test
    void 출고가_아닌_분류에_출고_요청_번호를_붙이면_400이다() throws Exception {
        long order = saveOutboundOrder(organization);
        loginStaff(writerId);

        send(post(HANDOVERS), handoverLinkJson("INBOUND", "입고 인계", order))
                .andExpect(status().isBadRequest());
        long id = createHandover("OUTBOUND", "출고 인계");
        send(patch(HANDOVERS + "/{id}", id), handoverLinkJson("QUALITY", "품질 인계", order))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(HANDOVERS))
                .andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    void 없는_출고_요청이나_다른_조직의_출고_요청이나_0_음수_번호는_연결할_수_없다() throws Exception {
        Organization other = saveOrganization("다른 조직");
        long foreignOrder = saveOutboundOrder(other);
        loginStaff(writerId);

        send(post(HANDOVERS), handoverLinkJson("OUTBOUND", "없는 번호", 999999L))
                .andExpect(status().isNotFound());
        send(post(HANDOVERS), handoverLinkJson("OUTBOUND", "남의 조직 번호", foreignOrder))
                .andExpect(status().isNotFound());
        send(post(HANDOVERS), handoverLinkJson("OUTBOUND", "0번", 0L))
                .andExpect(status().isBadRequest());
        send(post(HANDOVERS), handoverLinkJson("OUTBOUND", "음수", -3L))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(HANDOVERS))
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void 수정으로_출고_요청_번호를_바꾸고_보내지_않으면_연결이_지워진다() throws Exception {
        long first = saveOutboundOrder(organization);
        Customer another = customerRepository.save(Customer.create(organization, "BOARD-C2", "다른 출고처", null));
        long second = outboundOrderRepository
                .save(OutboundOrder.create(organization, another, LocalDateTime.now(outboundClock))).getId();
        loginStaff(writerId);
        long id = idOf(send(post(HANDOVERS), handoverLinkJson("OUTBOUND", "출고 인계", first))
                .andExpect(status().isCreated()));

        send(patch(HANDOVERS + "/{id}", id), handoverLinkJson("OUTBOUND", "출고 인계", second))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outboundOrderId").value((int) second));
        send(patch(HANDOVERS + "/{id}", id), handoverLinkJson("OUTBOUND", "출고 인계", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outboundOrderId").doesNotExist());
        mockMvc.perform(get(HANDOVERS + "/{id}", id))
                .andExpect(jsonPath("$.data.outboundOrderId").doesNotExist());
    }

    @Test
    void 분류를_출고에서_바꾸면서_번호를_함께_보내지_않으면_연결이_지워진다() throws Exception {
        long order = saveOutboundOrder(organization);
        loginStaff(writerId);
        long id = idOf(send(post(HANDOVERS), handoverLinkJson("OUTBOUND", "출고 인계", order))
                .andExpect(status().isCreated()));

        send(patch(HANDOVERS + "/{id}", id), handoverLinkJson("INBOUND", "입고로 변경", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.category").value("INBOUND"))
                .andExpect(jsonPath("$.data.outboundOrderId").doesNotExist());
    }

    @Test
    void 작성자는_댓글을_수정하고_상세에_수정_시각이_담긴다() throws Exception {
        loginStaff(writerId);
        long handover = createHandover("INBOUND", "인계");
        long comment = createComment(handover, "처음 내용");
        mockMvc.perform(get(HANDOVERS + "/{id}", handover))
                .andExpect(jsonPath("$.data.comments[0].updatedAt").doesNotExist());

        send(patch(HANDOVERS + "/{id}/comments/{commentId}", handover, comment), "{ \"content\": \"고친 내용\" }")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value((int) comment))
                .andExpect(jsonPath("$.data.content").value("고친 내용"))
                .andExpect(jsonPath("$.data.writerId").value((int) writerId))
                .andExpect(jsonPath("$.data.updatedAt").isNotEmpty());

        mockMvc.perform(get(HANDOVERS + "/{id}", handover))
                .andExpect(jsonPath("$.data.comments[0].content").value("고친 내용"))
                .andExpect(jsonPath("$.data.comments[0].updatedAt").isNotEmpty());
    }

    @Test
    void 댓글_수정은_작성자_본인만_할_수_있고_관리자도_403이다() throws Exception {
        loginStaff(writerId);
        long handover = createHandover("INBOUND", "인계");
        long comment = createComment(handover, "처음 내용");

        loginAdmin();
        send(patch(HANDOVERS + "/{id}/comments/{commentId}", handover, comment), "{ \"content\": \"관리자가 고침\" }")
                .andExpect(status().isForbidden());
        loginStaff(otherStaffId);
        send(patch(HANDOVERS + "/{id}/comments/{commentId}", handover, comment), "{ \"content\": \"남이 고침\" }")
                .andExpect(status().isForbidden());

        mockMvc.perform(get(HANDOVERS + "/{id}", handover))
                .andExpect(jsonPath("$.data.comments[0].content").value("처음 내용"))
                .andExpect(jsonPath("$.data.comments[0].updatedAt").doesNotExist());
    }

    @Test
    void 댓글_수정에서_빈_내용과_1001자는_400이고_1000자는_된다() throws Exception {
        loginStaff(writerId);
        long handover = createHandover("INBOUND", "인계");
        long comment = createComment(handover, "처음 내용");

        send(patch(HANDOVERS + "/{id}/comments/{commentId}", handover, comment), "{ \"content\": \"\" }")
                .andExpect(status().isBadRequest());
        send(patch(HANDOVERS + "/{id}/comments/{commentId}", handover, comment), "{ \"content\": \"   \" }")
                .andExpect(status().isBadRequest());
        send(patch(HANDOVERS + "/{id}/comments/{commentId}", handover, comment), "{}")
                .andExpect(status().isBadRequest());
        send(patch(HANDOVERS + "/{id}/comments/{commentId}", handover, comment),
                "{ \"content\": \"%s\" }".formatted("가".repeat(1001)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(HANDOVERS + "/{id}", handover))
                .andExpect(jsonPath("$.data.comments[0].content").value("처음 내용"));

        send(patch(HANDOVERS + "/{id}/comments/{commentId}", handover, comment),
                "{ \"content\": \"%s\" }".formatted("가".repeat(1000)))
                .andExpect(status().isOk());
    }

    @Test
    void 없는_댓글이나_다른_글의_댓글이나_공지_주소로는_수정할_수_없다() throws Exception {
        loginStaff(writerId);
        long first = createHandover("INBOUND", "첫 글");
        long second = createHandover("INBOUND", "둘째 글");
        long comment = createComment(first, "첫 글의 댓글");
        long notice = createNoticeAsAdmin("공지");

        loginStaff(writerId);
        send(patch(HANDOVERS + "/{id}/comments/{commentId}", first, 999999L), "{ \"content\": \"수정\" }")
                .andExpect(status().isNotFound());
        send(patch(HANDOVERS + "/{id}/comments/{commentId}", second, comment), "{ \"content\": \"수정\" }")
                .andExpect(status().isNotFound());
        send(patch(HANDOVERS + "/{id}/comments/{commentId}", notice, comment), "{ \"content\": \"수정\" }")
                .andExpect(status().isNotFound());
    }

    @Test
    void 다른_조직의_댓글은_수정할_수_없다() throws Exception {
        loginStaff(writerId);
        long handover = createHandover("INBOUND", "인계");
        long comment = createComment(handover, "우리 댓글");

        login(saveOrganization("남의 조직"), 9L, "ROLE_INBOUND_STAFF");
        send(patch(HANDOVERS + "/{id}/comments/{commentId}", handover, comment), "{ \"content\": \"침입\" }")
                .andExpect(status().isNotFound());
    }

    @Test
    void 다른_글의_댓글_ID로는_삭제할_수_없다() throws Exception {
        long first = createHandover("INBOUND", "첫 글");
        long second = createHandover("INBOUND", "둘째 글");
        long comment = createComment(first, "첫 글의 댓글");

        mockMvc.perform(delete(HANDOVERS + "/{id}/comments/{commentId}", second, comment))
                .andExpect(status().isNotFound());
    }

    @Test
    void 댓글은_1000자까지이고_공지에는_달_수_없다() throws Exception {
        long handover = createHandover("INBOUND", "길이 확인");
        createComment(handover, "가".repeat(1000));
        send(post(HANDOVERS + "/{id}/comments", handover), "{ \"content\": \"%s\" }".formatted("가".repeat(1001)))
                .andExpect(status().isBadRequest());

        long notice = createNotice("공지", false);
        send(post(HANDOVERS + "/{id}/comments", notice), "{ \"content\": \"댓글\" }")
                .andExpect(status().isNotFound());
    }

    // ---------- 감사 로그 ----------

    private List<AuditLog> auditLogs() {
        return auditLogRepository.findAll().stream()
                .filter(log -> log.getOrganization().getId().equals(organization.getId()))
                .sorted(Comparator.comparing(AuditLog::getId))
                .toList();
    }

    @Test
    void 처리_상태가_바뀔_때만_바꾼_사람을_감사_로그에_남긴다() throws Exception {
        loginStaff(writerId);
        long id = createHandover("INBOUND", "상태 기록");
        loginStaff(otherStaffId);

        send(patch(HANDOVERS + "/{id}/status", id), "{ \"status\": \"DONE\" }").andExpect(status().isOk());
        send(patch(HANDOVERS + "/{id}/status", id), "{ \"status\": \"DONE\" }").andExpect(status().isOk());

        assertThat(auditLogs()).singleElement().satisfies(log -> {
            assertThat(log.getAction()).isEqualTo("HANDOVER_STATUS_CHANGED");
            assertThat(log.getUser().getId()).isEqualTo(otherStaffId);
            assertThat(log.getTargetType()).isEqualTo("BoardPost");
            assertThat(log.getTargetId()).isEqualTo(id);
            assertThat(log.getChangeSummary()).isEqualTo("처리 상태: OPEN → DONE");
        });
    }

    @Test
    void 공지_인수인계_댓글을_삭제하면_감사_로그를_남긴다() throws Exception {
        long notice = createNotice("가".repeat(200), false);
        loginStaff(writerId);
        long handover = createHandover("INBOUND", "지울 인계");
        long comment = createComment(handover, "지울 댓글");

        mockMvc.perform(delete(HANDOVERS + "/{id}/comments/{commentId}", handover, comment))
                .andExpect(status().isOk());
        mockMvc.perform(delete(HANDOVERS + "/{id}", handover)).andExpect(status().isOk());
        loginAdmin();
        mockMvc.perform(delete(NOTICES + "/{id}", notice)).andExpect(status().isOk());

        assertThat(auditLogs()).extracting(AuditLog::getAction, AuditLog::getTargetId, log -> log.getUser().getId())
                .containsExactly(
                        tuple("NOTICE_CREATED", notice, adminId),
                        tuple("BOARD_COMMENT_DELETED", comment, writerId),
                        tuple("HANDOVER_DELETED", handover, writerId),
                        tuple("NOTICE_DELETED", notice, adminId));
        assertThat(auditLogs().get(3).getChangeSummary())
                .isEqualTo("작성자 " + adminId + ", 제목: " + "가".repeat(200));
    }

    @Test
    void 공지를_등록하고_수정하면_바뀐_항목을_감사_로그에_남긴다() throws Exception {
        long notice = createNotice("처음 제목", false);

        send(patch(NOTICES + "/{id}", notice), noticeJson("바꾼 제목", "본문", true)).andExpect(status().isOk());
        send(patch(NOTICES + "/{id}", notice), """
                { "title": "바꾼 제목", "content": "바꾼 본문", "pinned": true, "displayStartDate": "2030-01-01" }
                """).andExpect(status().isOk());

        assertThat(auditLogs()).extracting(AuditLog::getAction, AuditLog::getTargetId,
                        log -> log.getUser().getId(), AuditLog::getChangeSummary)
                .containsExactly(
                        tuple("NOTICE_CREATED", notice, adminId, "제목: 처음 제목"),
                        tuple("NOTICE_UPDATED", notice, adminId, "변경: 제목, 고정 여부 / 제목: 바꾼 제목"),
                        tuple("NOTICE_UPDATED", notice, adminId, "변경: 본문, 노출 기간 / 제목: 바꾼 제목"));
    }

    @Test
    void 공지_저장이_거부되거나_바뀐_내용이_없으면_감사_로그를_남기지_않는다() throws Exception {
        long notice = createNotice("그대로", false);

        send(patch(NOTICES + "/{id}", notice), noticeJson("그대로", "본문", false)).andExpect(status().isOk());
        send(patch(NOTICES + "/{id}", notice), noticeJson(" ", "본문", false)).andExpect(status().isBadRequest());
        loginStaff(writerId);
        send(post(NOTICES), noticeJson("직원 공지", "본문", false)).andExpect(status().isForbidden());
        send(patch(NOTICES + "/{id}", notice), noticeJson("직원 수정", "본문", false)).andExpect(status().isForbidden());

        assertThat(auditLogs()).extracting(AuditLog::getAction).containsExactly("NOTICE_CREATED");
    }

    @Test
    void 권한이_없어_거부된_삭제는_감사_로그를_남기지_않는다() throws Exception {
        loginStaff(writerId);
        long handover = createHandover("INBOUND", "남의 글");
        loginStaff(otherStaffId);

        mockMvc.perform(delete(HANDOVERS + "/{id}", handover)).andExpect(status().isForbidden());

        assertThat(auditLogs()).isEmpty();
    }

    // ---------- 조직 범위·유형·인증 ----------

    @Test
    void 다른_조직의_글과_댓글은_404이고_목록에도_없다() throws Exception {
        long notice = createNotice("우리 공지", true);
        long handover = createHandover("INBOUND", "우리 인계");
        long comment = createComment(handover, "우리 댓글");
        login(saveOrganization("남의 조직"), 9L, "ROLE_ORG_ADMIN");

        mockMvc.perform(get(NOTICES + "/{id}", notice)).andExpect(status().isNotFound());
        send(patch(NOTICES + "/{id}", notice), noticeJson("수정", "본문", false))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete(NOTICES + "/{id}", notice)).andExpect(status().isNotFound());
        mockMvc.perform(get(HANDOVERS + "/{id}", handover)).andExpect(status().isNotFound());
        send(patch(HANDOVERS + "/{id}/status", handover), "{ \"status\": \"DONE\" }")
                .andExpect(status().isNotFound());
        mockMvc.perform(delete(HANDOVERS + "/{id}", handover)).andExpect(status().isNotFound());
        send(post(HANDOVERS + "/{id}/comments", handover), "{ \"content\": \"침입\" }")
                .andExpect(status().isNotFound());
        mockMvc.perform(delete(HANDOVERS + "/{id}/comments/{commentId}", handover, comment))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(NOTICES)).andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get(NOTICES + "/pinned")).andExpect(jsonPath("$.data").value(empty()));
        mockMvc.perform(get(HANDOVERS)).andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void 주소와_글_유형이_다르면_404다() throws Exception {
        long notice = createNotice("공지", false);
        long handover = createHandover("INBOUND", "인계");

        mockMvc.perform(get(NOTICES + "/{id}", handover)).andExpect(status().isNotFound());
        mockMvc.perform(get(HANDOVERS + "/{id}", notice)).andExpect(status().isNotFound());
        mockMvc.perform(delete(NOTICES + "/{id}", handover)).andExpect(status().isNotFound());
    }

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        mockMvc.perform(get(NOTICES).with(anonymous())).andExpect(status().isUnauthorized());
        mockMvc.perform(get(HANDOVERS).with(anonymous())).andExpect(status().isUnauthorized());
    }
}
