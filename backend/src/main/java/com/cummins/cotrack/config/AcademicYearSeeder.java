package com.cummins.cotrack.config;

import com.cummins.cotrack.web.AcademicYears;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Seeds the new-year catalog only after DataSeeder has populated the legacy curriculum. */
@Component
@Order(1)
public class AcademicYearSeeder implements ApplicationRunner {
    private final AcademicYears years;

    public AcademicYearSeeder(AcademicYears years) { this.years = years; }

    @Override public void run(ApplicationArguments args) { years.ensureStarterYear(); }
}
