package com.ram.los.config;

import com.ram.los.dto.CreateApplicationRequest;
import com.ram.los.entity.AppUser;
import com.ram.los.enums.EmploymentType;
import com.ram.los.enums.Role;
import com.ram.los.repository.AppUserRepository;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.WorkflowService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@Profile("dev")
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {

    private static final String DEMO_PASSWORD = "Demo@123";

    private final WorkflowService wf;
    private final AppUserRepository users;
    private final PasswordEncoder encoder;

    @Override
    public void run(String... args) {
        if (users.count() > 0) return;   // already seeded

        String hash = encoder.encode(DEMO_PASSWORD);
        for (String client : List.of("NIVARA", "VARTH")) {
            for (Role role : Role.values()) {
                AppUser u = new AppUser();
                u.setUsername(client.toLowerCase() + "." + role.name().toLowerCase());
                u.setPasswordHash(hash);
                u.setFullName(client + " " + role);
                u.setRole(role);
                u.setClientId(client);
                users.save(u);
            }
        }

        CurrentUser nivaraSales = new CurrentUser("nivara.sales", Role.SALES, "NIVARA");
        CurrentUser varthSales = new CurrentUser("varth.sales", Role.SALES, "VARTH");

        wf.create(new CreateApplicationRequest("Ravi Kumar", EmploymentType.SALARIED,
                50000.0, 5000.0, 3000000.0, 2000000.0, 240, 720), nivaraSales);
        wf.create(new CreateApplicationRequest("Suresh Babu", EmploymentType.SELF_EMP,
                60000.0, 8000.0, 4000000.0, 2500000.0, 240, 600), nivaraSales);
        wf.create(new CreateApplicationRequest("Arun Raj", EmploymentType.SALARIED,
                40000.0, 3000.0, 900000.0, 700000.0, 60, 680), varthSales);

        log.info("Seeded 6 demo users (password {}) and 3 applications", DEMO_PASSWORD);
    }
}