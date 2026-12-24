package com.foodlogistics.board.boardComment;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.board.boardPost.BoardPost;
import com.foodlogistics.board.boardPost.BoardPostCategory;
import com.foodlogistics.board.boardPost.BoardPostRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 인수인계 댓글 수정 도메인 동작과 수정 시각 저장을 확인한다. (#124)
@SpringBootTest
@Transactional
class BoardCommentEditTest {

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    UserRepository userRepository;

    @Autowired
    BoardPostRepository boardPostRepository;

    @Autowired
    BoardCommentRepository boardCommentRepository;

    @Autowired
    EntityManager entityManager;

    private BoardComment comment;

    @BeforeEach
    void setUp() {
        Organization organization = organizationRepository
                .save(new Organization(null, OrganizationStatus.ACTIVE, "댓글 수정 테스트 조직"));
        User writer = userRepository.save(User.builder()
                .loginId("comment-edit-writer")
                .encodedPassword("encoded-password")
                .name("comment-edit-writer")
                .organization(organization)
                .build());
        BoardPost post = boardPostRepository.save(
                BoardPost.createHandover(organization, writer, BoardPostCategory.INBOUND, "인계", "본문", null));
        comment = boardCommentRepository.save(BoardComment.create(post, writer, "처음 내용"));
    }

    @Test
    void 새_댓글은_수정_시각이_비어_있다() {
        assertThat(comment.getUpdatedAt()).isNull();
    }

    @Test
    void 수정하면_내용이_바뀌고_수정_시각이_채워진다() {
        LocalDateTime before = LocalDateTime.now();

        comment.edit("고친 내용", LocalDateTime.now());

        assertThat(comment.getContent()).isEqualTo("고친 내용");
        assertThat(comment.getUpdatedAt()).isAfterOrEqualTo(before);
    }

    @Test
    void 수정한_내용과_수정_시각은_저장되고_작성_시각은_그대로다() {
        LocalDateTime createdAt = comment.getCreatedAt();
        comment.edit("고친 내용", LocalDateTime.now());
        boardCommentRepository.flush();
        entityManager.clear();

        BoardComment reloaded = boardCommentRepository.findById(comment.getId()).orElseThrow();

        assertThat(reloaded.getContent()).isEqualTo("고친 내용");
        assertThat(reloaded.getUpdatedAt()).isNotNull();
        assertThat(reloaded.getCreatedAt()).isEqualTo(createdAt);
    }

    @Test
    void 빈_내용이나_공백이나_null로는_수정할_수_없고_기존_값이_남는다() {
        for (String invalid : new String[]{null, "", "   "}) {
            assertThatThrownBy(() -> comment.edit(invalid, LocalDateTime.now()))
                    .isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).getErrorCode())
                    .isEqualTo(ErrorCode.VALIDATION_FAILED);
        }
        assertThat(comment.getContent()).isEqualTo("처음 내용");
        assertThat(comment.getUpdatedAt()).isNull();
    }

    @Test
    void 내용은_1000자까지_수정할_수_있고_1001자는_거부한다() {
        comment.edit("가".repeat(1000), LocalDateTime.now());
        assertThat(comment.getContent()).hasSize(1000);

        assertThatThrownBy(() -> comment.edit("가".repeat(1001), LocalDateTime.now()))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(comment.getContent()).hasSize(1000);
    }

    @Test
    void 두_번_수정하면_수정_시각이_뒤로_갱신된다() throws InterruptedException {
        comment.edit("첫 수정", LocalDateTime.now());
        LocalDateTime first = comment.getUpdatedAt();
        Thread.sleep(5);

        comment.edit("두 번째 수정", LocalDateTime.now());

        assertThat(comment.getUpdatedAt()).isAfter(first);
        assertThat(comment.getContent()).isEqualTo("두 번째 수정");
    }
}
