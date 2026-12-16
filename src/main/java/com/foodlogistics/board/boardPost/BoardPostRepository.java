package com.foodlogistics.board.boardPost;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BoardPostRepository extends JpaRepository<BoardPost, Long> {

    // 상세 보기
    Optional<BoardPost> findByIdAndOrganizationIdAndPostType(Long id, Long organizationId, BoardPostType postType);

    // 고정 공지 (최신순)
    @Query("""
            select p from BoardPost p
            where p.organization.id = :organizationId
            and p.postType = :postType
            and p.pinned = true
            order by p.createdAt desc
            """)
    List<BoardPost> findPinned(@Param("organizationId") Long organizationId,
                               @Param("postType") BoardPostType postType);

    // 목록 검색
    @Query("""
            select p from BoardPost p
            where p.organization.id = :organizationId
            and p.postType = :postType
            and (:category is null or p.category = :category)
            and (:status is null or p.status = :status)
            and (:writerId is null or p.writer.id = :writerId)
            and (:keyword is null or p.title like concat('%', :keyword, '%'))
            """)
    Page<BoardPost> searchPage(@Param("organizationId") Long organizationId,
                               @Param("postType") BoardPostType postType,
                               @Param("category") BoardPostCategory category,
                               @Param("status") BoardPostStatus status,
                               @Param("writerId") Long writerId,
                               @Param("keyword") String keyword,
                               Pageable pageable);
}
