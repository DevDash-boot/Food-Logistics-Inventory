package com.foodlogistics.board.boardComment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BoardCommentRepository extends JpaRepository<BoardComment, Long> {

    // 댓글 목록 조회 (최신순)
    @Query("""
            select c from BoardComment c
            where c.post.id = :postId
            order by c.createdAt desc, c.id desc
            """)
    List<BoardComment> findComments(@Param("postId") Long postId);

    // 한 건 조회
    Optional<BoardComment> findByIdAndPostId(Long id, Long postId);

    // 댓글 삭제
    void deleteByPostId(Long postId);
}
