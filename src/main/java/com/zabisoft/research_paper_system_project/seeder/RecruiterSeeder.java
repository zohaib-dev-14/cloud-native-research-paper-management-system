package com.zabisoft.research_paper_system_project.seeder;

import com.zabisoft.research_paper_system_project.entities.User;
import com.zabisoft.research_paper_system_project.enums.Role;
import com.zabisoft.research_paper_system_project.repositories.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

//@Component
@RequiredArgsConstructor
public class RecruiterSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${RECRUITER_NAME}")
    private String recruiterName;

    @Value("${RECRUITER_EMAIL}")
    private String recruiterEmail;

    @Value("${RECRUITER_PASSWORD}")
    private String recruiterPassword;
    @Override
    public void run(String... args) throws Exception {
        boolean recruiterExists = userRepository
                .findByEmail(recruiterName)
                .isPresent();

        if (!recruiterExists) {
            User recruiter = new User();
            recruiter.setName(recruiterName);
            recruiter.setEmail(recruiterEmail);
            recruiter.setPassword(passwordEncoder.encode(recruiterPassword));
            recruiter.setRole(
                    Role.READER
            );
            recruiter.setVerified(true);
            userRepository.save(recruiter);
            System.out.println(">>> Demo recruiter user seeded successfully!");
        }
    }
}
