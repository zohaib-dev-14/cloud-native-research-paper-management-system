package com.zabisoft.research_paper_system_project.repositories;

import com.zabisoft.research_paper_system_project.ResearchPaperSystemProjectApplication;
import com.zabisoft.research_paper_system_project.entities.User;
import com.zabisoft.research_paper_system_project.enums.Expertise;
import com.zabisoft.research_paper_system_project.enums.Role;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.cache.CacheManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@DataJpaTest
@ContextConfiguration(classes = ResearchPaperSystemProjectApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE) // H2 se mat badlo
class UserRepositoryIT {

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private CacheManager cacheManager;   // NAYA: @EnableCaching ko bean chahiye, repository tests mein cache use nahi hota
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void dbProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        // purani H2 dialect wali property ko override karo

    }

    @Autowired
    private UserRepository userRepository;


    // ---------------------------------------------------------------- helpers

    private User newUser(String email, Role role, Expertise... expertises) {
        User u = new User();
        u.setName("Test User");
        u.setEmail(email);
        u.setPassword("hashed-password");
        u.setRole(role);
        u.setExpertises(Set.of(expertises));
        return u;
    }

    private Expertise firstExpertise() {
        return Expertise.values()[0];
    }

    private Expertise secondExpertise() {
        return Expertise.values()[1]; // enum mein kam az kam 2 values honi chahiye
    }

    // ================================================== BaseEntity (id, timestamps)

    @Test
    void save_generatesUuid_andSetsCreatedAt_butNotUpdatedAt() {
        User saved = userRepository.saveAndFlush(newUser("a@x.com", Role.RESEARCHER));

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNull(); // @PreUpdate abhi nahi chala
    }

    @Test
    void update_setsUpdatedAt() {
        User saved = userRepository.saveAndFlush(newUser("a@x.com", Role.RESEARCHER));

        saved.setName("Changed Name");
        userRepository.saveAndFlush(saved);

        assertThat(saved.getUpdatedAt()).isNotNull(); // @PreUpdate chala
    }

    // ================================================== existsByEmail / findByEmail

    @Test
    void existsByEmail_returnsTrue_forExistingEmail_andFalseOtherwise() {
        userRepository.saveAndFlush(newUser("exists@x.com", Role.RESEARCHER));

        assertThat(userRepository.existsByEmail("exists@x.com")).isTrue();
        assertThat(userRepository.existsByEmail("missing@x.com")).isFalse();
    }

    @Test
    void findByEmail_returnsUser_whenPresent_andEmptyWhenAbsent() {
        userRepository.saveAndFlush(newUser("find@x.com", Role.REVIEWER));

        Optional<User> found = userRepository.findByEmail("find@x.com");
        Optional<User> missing = userRepository.findByEmail("nobody@x.com");

        assertThat(found).isPresent();
        assertThat(found.get().getRole()).isEqualTo(Role.REVIEWER);
        assertThat(missing).isEmpty();
    }

    @Test
    void findByEmail_isCaseSensitive_soServiceMustNormalizeEmail() {
        // Real DB ka behavior: Repository khud lowercase nahi karti.
        // Isiliye OTPService mein normalizeEmail() zaroori hai.
        userRepository.saveAndFlush(newUser("case@x.com", Role.RESEARCHER));

        assertThat(userRepository.findByEmail("CASE@x.com")).isEmpty();
    }

    // ================================================== constraints (DB ka asli kaam)

    @Test
    void save_duplicateEmail_violatesUniqueConstraint() {
        userRepository.saveAndFlush(newUser("dup@x.com", Role.RESEARCHER));

        assertThatThrownBy(() ->
                userRepository.saveAndFlush(newUser("dup@x.com", Role.READER)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void save_withNullName_violatesNotNullConstraint() {
        User u = newUser("noname@x.com", Role.RESEARCHER);
        u.setName(null);

        assertThatThrownBy(() -> userRepository.saveAndFlush(u))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ================================================== role queries + pagination

    @Test
    void findReviewerByRole_returnsOnlyThatRole_withPagination() {
        userRepository.save(newUser("r1@x.com", Role.REVIEWER));
        userRepository.save(newUser("r2@x.com", Role.REVIEWER));
        userRepository.save(newUser("r3@x.com", Role.REVIEWER));
        userRepository.save(newUser("res@x.com", Role.RESEARCHER));
        userRepository.flush();

        Page<User> page = userRepository.findReviewerByRole(Role.REVIEWER, PageRequest.of(0, 2));

        assertThat(page.getTotalElements()).isEqualTo(3);   // researcher shamil nahi
        assertThat(page.getTotalPages()).isEqualTo(2);
        assertThat(page.getContent()).hasSize(2);           // page size ka asar
        assertThat(page.getContent()).allMatch(u -> u.getRole() == Role.REVIEWER);
    }

    @Test
    void findReviewerByRole_secondPage_returnsRemainingItems() {
        userRepository.save(newUser("r1@x.com", Role.REVIEWER));
        userRepository.save(newUser("r2@x.com", Role.REVIEWER));
        userRepository.save(newUser("r3@x.com", Role.REVIEWER));
        userRepository.flush();

        Page<User> page2 = userRepository.findReviewerByRole(Role.REVIEWER, PageRequest.of(1, 2));

        assertThat(page2.getContent()).hasSize(1);
    }

    // ================================================== custom @Query (expertise)

    @Test
    void findReviewerByExpertises_filtersByRoleAndExpertise() {
        Expertise e1 = firstExpertise();
        Expertise e2 = secondExpertise();

        userRepository.save(newUser("rev-e1@x.com", Role.REVIEWER, e1));
        userRepository.save(newUser("rev-e2@x.com", Role.REVIEWER, e2));
        userRepository.save(newUser("rev-both@x.com", Role.REVIEWER, e1, e2));
        userRepository.save(newUser("res-e1@x.com", Role.RESEARCHER, e1)); // role galat
        userRepository.flush();

        Page<User> result = userRepository.findReviewerByExpertises(
                Role.REVIEWER, e1, PageRequest.of(0, 10));

        assertThat(result.getContent()).extracting(User::getEmail)
                .containsExactlyInAnyOrder("rev-e1@x.com", "rev-both@x.com");
    }

    @Test
    void findReviewerByExpertises_noMatch_returnsEmptyPage() {
        userRepository.save(newUser("rev@x.com", Role.REVIEWER, firstExpertise()));
        userRepository.flush();

        Page<User> result = userRepository.findReviewerByExpertises(
                Role.REVIEWER, secondExpertise(), PageRequest.of(0, 10));

        assertThat(result.getContent()).extracting(User::getEmail).isEmpty();
        assertThat(result.getTotalElements()).isZero();
    }

    // ================================================== ElementCollection round trip

    @Test
    void expertises_arePersisted_andLoadedBack() {
        Expertise e1 = firstExpertise();
        Expertise e2 = secondExpertise();
        UUID id = userRepository.saveAndFlush(newUser("exp@x.com", Role.REVIEWER, e1, e2)).getId();

        entityManager.clear(); // cache saaf: ab data asli DB se aayega

        User loaded = userRepository.findById(id).orElseThrow();
        assertThat(loaded.getExpertises()).containsExactlyInAnyOrder(e1, e2);
    }

    // ================================================== findReviewerById

    @Test
    void findReviewerById_returnsUser_whenPresent_andEmptyWhenAbsent() {
        UUID id = userRepository.saveAndFlush(newUser("byid@x.com", Role.REVIEWER)).getId();

        assertThat(userRepository.findByIdAndRole(id, Role.REVIEWER)).isPresent();
        assertThat(userRepository.findByIdAndRole(UUID.randomUUID(), Role.RESEARCHER)).isEmpty();
    }

    @Test
    void findReviewerById_alsoReturnsNonReviewers_provingTheNameMisleads() {
        UUID id = userRepository.saveAndFlush(newUser("res@x.com", Role.RESEARCHER)).getId();

        assertThat(userRepository.findByIdAndRole(id, Role.RESEARCHER)).isPresent(); // RESEARCHER mil gaya
    }
}