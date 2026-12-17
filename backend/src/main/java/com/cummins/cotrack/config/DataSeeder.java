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
import java.util.List;
import java.util.Map;

/**
 * Seeds the 11 Program Outcomes (PO1-PO11, no PO12, no PSOs), the 2023-pattern
 * curriculum from classpath:curriculum.json, and Final Year (BTech Sem 7 & 8) ENTC courses.
 */
@Component
@org.springframework.core.annotation.Order(0)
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
        seedFinalYearCourses();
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

    private void seedFinalYearCourses() {
        record SeedCourse(String code, String name, String type, int sem, int cr, int ise, int ese, int prOr, List<String> cos) {}

        List<SeedCourse> finalYear = List.of(
                new SeedCourse("23PCEC701", "WIRELESS AND MOBILE COMMUNICATION", "Theory", 7, 3, 50, 50, 0, List.of(
                        "Explain cellular system architecture, propagation models, and fading channels.",
                        "Apply modulation, diversity, and equalization techniques to wireless links.",
                        "Analyze capacity and interference in 4G/5G multiple-access wireless networks.",
                        "Evaluate modern wireless standards and protocols for real-world deployment."
                )),
                new SeedCourse("23PCEC701L", "WIRELESS COMMUNICATION LAB", "Lab", 7, 1, 25, 0, 25, List.of(
                        "Demonstrate RF channel modeling and link budget measurements using simulation tools.",
                        "Implement digital modulation and OFDM transceivers on SDR hardware.",
                        "Analyze bit error rate performance under multipath fading conditions.",
                        "Develop a wireless communication prototype in a team environment."
                )),
                new SeedCourse("23PEEC702", "PROGRAMME ELECTIVE - III (DEEP LEARNING FOR SIGNAL PROCESSING)", "Elective", 7, 3, 50, 50, 0, List.of(
                        "Explain neural network architectures used for speech, image, and time-series data.",
                        "Apply convolutional and recurrent models to classify biomedical and RF signals.",
                        "Analyze model generalization, overfitting, and computational trade-offs.",
                        "Design and evaluate an end-to-end deep learning pipeline for an ENTC application."
                )),
                new SeedCourse("23OEEC703", "OPEN ELECTIVE - I (INTERNET OF THINGS & EDGE AI)", "Elective", 7, 3, 50, 50, 0, List.of(
                        "Explain IoT layered architecture, sensor interfaces, and lightweight messaging protocols.",
                        "Apply embedded microcontrollers and cloud dashboards for real-time telemetry.",
                        "Analyze latency, power consumption, and security risks in edge deployments.",
                        "Design a smart IoT solution addressing societal or industrial requirements."
                )),
                new SeedCourse("23PRJ704", "B.TECH PROJECT STAGE - I", "Project", 7, 4, 50, 0, 50, List.of(
                        "Investigate literature and define an engineering problem statement with clear specifications.",
                        "Analyze alternative system architectures, components, and feasibility trade-offs.",
                        "Design preliminary hardware/software modules using modern engineering tools.",
                        "Communicate technical progress effectively through documentation and oral presentations."
                )),
                new SeedCourse("23PEEC801", "PROGRAMME ELECTIVE - IV (SATELLITE & RADAR SYSTEMS)", "Elective", 8, 3, 50, 50, 0, List.of(
                        "Explain orbital mechanics, satellite subsystems, and radar range equations.",
                        "Apply link budget and Doppler processing calculations to tracking systems.",
                        "Analyze signal-to-noise ratio and clutter rejection in modern radar architectures.",
                        "Evaluate satellite and radar applications for remote sensing and navigation."
                )),
                new SeedCourse("23OEEC802", "OPEN ELECTIVE - II (CYBER-PHYSICAL SYSTEMS & AUTOMATION)", "Elective", 8, 3, 50, 50, 0, List.of(
                        "Explain feedback control loops, industrial buses, and real-time scheduling.",
                        "Apply PLC/embedded controllers to automate cyber-physical workflows.",
                        "Analyze reliability, safety, and fault tolerance in networked control systems.",
                        "Evaluate ethical, safety, and environmental impacts of industrial automation."
                )),
                new SeedCourse("23PRJ803", "B.TECH PROJECT STAGE - II / INTERNSHIP", "Project", 8, 8, 100, 0, 100, List.of(
                        "Implement and integrate the complete hardware/software prototype meeting design specifications.",
                        "Analyze experimental test results and validate system performance against benchmarks.",
                        "Demonstrate teamwork, project management, and professional ethics during execution.",
                        "Communicate project outcomes through a comprehensive thesis and technical defense."
                ))
        );

        int added = 0;
        for (SeedCourse sc : finalYear) {
            if (courseRepo.findByCode(sc.code()).isPresent()) continue;
            Course c = new Course();
            c.setCode(sc.code());
            c.setName(sc.name());
            c.setCourseType(sc.type());
            c.setYear("BTech");
            c.setSemester(sc.sem());
            c.setCredits(sc.cr());
            c.setIseMarks(sc.ise());
            c.setEseMarks(sc.ese());
            c.setPrOrMarks(sc.prOr());
            c.setTotalMarks(sc.ise() + sc.ese() + sc.prOr());
            courseRepo.save(c);
            added++;

            int num = 1;
            for (String desc : sc.cos()) {
                CourseOutcome co = new CourseOutcome();
                co.setCourse(c);
                co.setCoNumber(num++);
                co.setDescription(desc);
                co.setPlaceholder(false);
                coRepo.save(co);
            }
        }
        if (added > 0) log.info("Seeded {} Final Year (BTech) courses", added);
    }
}