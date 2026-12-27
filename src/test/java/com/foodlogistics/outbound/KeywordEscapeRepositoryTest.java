package com.foodlogistics.outbound;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.board.boardPost.BoardPost;
import com.foodlogistics.board.boardPost.BoardPostRepository;
import com.foodlogistics.board.boardPost.BoardPostType;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

// 검색어의 %와 _는 글자 그대로 찾는다.
@SpringBootTest
@Transactional
class KeywordEscapeRepositoryTest {

    @Autowired OrganizationRepository organizationRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired BoardPostRepository boardPostRepository;
    @Autowired UserRepository userRepository;

    private Organization organization;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "검색 조직"));
    }

    @Test
    void 출고처_검색() {
        customerRepository.save(Customer.create(organization, "A1", "100% 마트", null));
        customerRepository.save(Customer.create(organization, "A2", "보통 마트", null));
        customerRepository.save(Customer.create(organization, "B_1", "느낌표! 마트", null));

        assertThat(customers("%")).containsExactly("100% 마트");
        assertThat(customers("_")).containsExactly("느낌표! 마트");
        assertThat(customers("!")).containsExactly("느낌표! 마트");
    }

    @Test
    void 게시글_검색() {
        User writer = userRepository.save(User.builder().loginId("escape-" + organization.getId())
                .encodedPassword("test-hash").name("작성자").organization(organization).build());
        boardPostRepository.save(BoardPost.createNotice(organization, writer, "할인 50% 안내", "본문", false, null, null));
        boardPostRepository.save(BoardPost.createNotice(organization, writer, "일반 안내", "본문", false, null, null));

        assertThat(boardPostRepository.searchPage(organization.getId(), BoardPostType.NOTICE,
                null, null, null, "%", null, Pageable.unpaged()).getContent())
                .extracting(BoardPost::getTitle).containsExactly("할인 50% 안내");
    }

    private java.util.List<String> customers(String keyword) {
        return customerRepository.searchPage(organization.getId(), keyword, null, Pageable.unpaged())
                .map(Customer::getName).getContent();
    }
}
