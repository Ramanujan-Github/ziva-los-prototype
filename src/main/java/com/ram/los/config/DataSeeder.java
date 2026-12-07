package com.ram.los.config;

import com.ram.los.dto.CreateApplicationRequest;
import com.ram.los.enums.EmploymentType;
import com.ram.los.service.WorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("dev")
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {

    private final WorkflowService wf;

    @Override
    public void run(String... args) {
        if (!wf.listApplications().isEmpty()) return;   // seed only an empty DB
        // ... your three wf.create(...) lines stay here
        wf.create(new CreateApplicationRequest("NIVARA", "Ravi Kumar", EmploymentType.SALARIED,
                50000.0, 5000.0, 3000000.0, 2000000.0, 240, 720));
        wf.create(new CreateApplicationRequest("NIVARA", "Suresh Babu", EmploymentType.SELF_EMP,
                60000.0, 8000.0, 4000000.0, 2500000.0, 240, 600));
        wf.create(new CreateApplicationRequest("VARTH", "Arun Raj", EmploymentType.SALARIED,
                40000.0, 3000.0, 900000.0, 700000.0, 60, 680));
    }
}
        