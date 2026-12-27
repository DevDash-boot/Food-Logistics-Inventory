package com.foodlogistics.board.boardPost;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface BoardPostRepository extends JpaRepository<BoardPost, Long> {

    // 상세 보기
    Optional<BoardPost> findByIdAndOrganizationIdAndPostType(Long id, Long organizationId, BoardPostType postType);

    // 고정 공지 (최신순), 오늘이 노출 기간 안인 것만. 시작일과 종료일 당일도 포함한다.
    @Query("""
            select p from BoardPost p
            where p.organization.id = :organizationId
            and p.postType = :postType
            and p.pinned = true
            and (p.displayStartDate is null or p.displayStartDate <= :today)
            and (p.displayEndDate is null or p.displayEndDate >= :today)
            order by p.createdAt desc
            """)
    List<BoardPost> findPinned(@Param("organizationId") Long organizationId,
                               @Param("postType") BoardPostType postType,
                               @Param("today") LocalDate today);

    // 목록 검색
    @Query("""
            select p from BoardPost p
            where p.organization.id = :organizationId
            and p.postType = :postType
            and (:category is null or p.category = :category)
            and (:status is null or p.status = :status)
            and (:writerId is null or p.writer.id = :writerId)
            and (:keyword is null or p.title like concat('%', replace(replace(replace(:keyword, '!', '!!'), '%', '!%'), '_', '!_'), '%') escape '!')
            and (:createdBefore is null or p.createdAt <= :createdBefore)
            """)
    Page<BoardPost> searchPage(@Param("organizationId") Long organizationId,
                               @Param("postType") BoardPostType postType,
                               @Param("category") BoardPostCategory category,
                               @Param("status") BoardPostStatus status,
                               @Param("writerId") Long writerId,
                               @Param("keyword") String keyword,
                               @Param("createdBefore") LocalDateTime createdBefore,
                               Pageable pageable);
}
