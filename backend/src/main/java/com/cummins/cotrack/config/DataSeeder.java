package com.cummins.cotrack.config;

import com.cummins.cotrack.model.*;
import com.cummins.cotrack.repo.Repositories.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Seeds the 11 Program Outcomes (PO1-PO11, no PO12, no PSOs) and the 2023-pattern
 * curriculum from classpath:curriculum.json. Idempotent: existing rows are never touched.
 */
@Component
public class DataSeeder implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final ProgramOutcomeRepository poRepo;
    private final CourseRepository courseRepo;
    private final CourseOutcomeRepository coRepo;
    private final ObjectMapper mapper;

    public DataSeeder(ProgramOutcomeRepository poRepo, CourseRepository courseRepo,
                      CourseOutcomeRepository coRepo, ObjectMapper mapper) {
        this.poRepo = poRepo;
        this.courseRepo = courseRepo;
        this.coRepo = coRepo;
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public void run(String... args) throws Exception {
        seedProgramOutcomes();
        seedCurriculum();
    }

    private void seedProgramOutcomes() {
        Map<String, String[]> pos = new LinkedHashMap<>();
        pos.put("PO1", new String[]{"Engineering Knowledge",
                "Apply fundamentals of math, science, and engineering specializations to solve complex problems."});
        pos.put("PO2", new String[]{"Problem Analysis",
                "Analyze complex engineering problems using first principles and research literature."});
        pos.put("PO3", new String[]{"Design/Development of Solutions",
                "Design solutions and systems considering public health, safety, and environmental impact (net zero carbon)."});
        pos.put("PO4", new String[]{"Conduct Investigations of Complex Problems",
                "Use research-based knowledge and experimental design to investigate complex problems."});
        pos.put("PO5", new String[]{"Engineering Tool Usage",
                "Apply modern engineering, IT, and prediction tools with an awareness of their limitations."});
        pos.put("PO6", new String[]{"The Engineer and The World",
                "Evaluate societal, health, safety, legal, cultural, and environmental impacts of engineering solutions (merging former PO6 and PO7)."});
        pos.put("PO7", new String[]{"Ethics",
                "Commit to professional ethics, responsibilities, diversity, and inclusion."});
        pos.put("PO8", new String[]{"Individual and Collaborative Team Work",
                "Function effectively as an individual, team member, or leader in multidisciplinary settings."});
        pos.put("PO9", new String[]{"Communication",
                "Communicate complex engineering activities effectively with peers and society."});
        pos.put("PO10", new String[]{"Project Management and Finance",
                "Apply engineering and management principles to manage projects in team environments."});
        pos.put("PO11", new String[]{"Life-Long Learning",
                "Engage in independent and lifelong learning amidst technological changes."});

        int n = 0;
        for (Map.Entry<String, String[]> e : pos.entrySet()) {
            if (poRepo.findByCode(e.getKey()).isPresent()) continue;
            ProgramOutcome po = new ProgramOutcome();
            po.setCode(e.getKey());
            po.setNumber(Integer.parseInt(e.getKey().substring(2)));
            po.setTitle(e.getValue()[0]);
            po.setDescription(e.getValue()[1]);
            poRepo.save(po);
            n++;
        }
        if (n > 0) log.info("Seeded {} program outcomes", n);
    }

    private void seedCurriculum() throws Exception {
        int courses = 0, cos = 0;
        try (InputStream in = new ClassPathResource("curriculum.json").getInputStream()) {
            JsonNode root = mapper.readTree(in);
            for (JsonNode c : root) {
                if (courseRepo.findByCode(c.get("code").asText()).isPresent()) continue;
                Course course = new Course();
                course.setCode(c.get("code").asText());
                course.setName(c.get("name").asText());
                course.setCourseType(c.get("type").asText());
                course.setYear(c.get("year").asText());
                course.setSemester(c.get("semester").asInt());
                course.setCredits(c.get("credits").asInt());
                course.setIseMarks(c.get("ise").asInt());
                course.setEseMarks(c.get("ese").asInt());
                course.setPrOrMarks(c.get("prOr").asInt());
                course.setTotalMarks(c.get("total").asInt());
                courseRepo.save(course);
                courses++;
                for (JsonNode o : c.get("outcomes")) {
                    CourseOutcome co = new CourseOutcome();
                    co.setCourse(course);
                    co.setCoNumber(o.get("n").asInt());
                    co.setDescription(o.get("text").asText());
                    co.setPlaceholder(o.get("placeholder").asBoolean());
                    coRepo.save(co);
                    cos++;
                }
            }
        }
        if (courses > 0) log.info("Seeded {} courses and {} course outcomes", courses, cos);
    }
}
