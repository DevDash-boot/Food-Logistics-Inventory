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
import com.jayway.jsonpath.JsonPath;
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

import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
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
                        tuple("BOARD_COMMENT_DELETED", comment, writerId),
                        tuple("HANDOVER_DELETED", handover, writerId),
                        tuple("NOTICE_DELETED", notice, adminId));
        assertThat(auditLogs().get(2).getChangeSummary())
                .isEqualTo("작성자 " + adminId + ", 제목: " + "가".repeat(200));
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
