package com.cummins.cotrack.service;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline, deterministic CO -> PO suggestion engine (no external API, no API key).
 * It reads the CO sentence, detects the Bloom action verb and domain cues, scores each of
 * PO1..PO11 and returns strength (1-3), a confidence percentage and a justification.
 * Faculty always review and approve; nothing here is final.
 */
@Component
public class SuggestionEngine {

    public record Suggestion(int poNumber, int strength, int confidence, String justification) {}

    private record Cue(int po, double weight, double cap, Pattern pattern, String reason) {}

    private static Pattern p(String regex) {
        // group(1) is the whole matched word, e.g. "analyze" rather than the stem "analy"
        return Pattern.compile("\\b((?:" + regex + ")\\w*)", Pattern.CASE_INSENSITIVE);
    }

    private static final List<Cue> CUES = List.of(
            // PO1 - Engineering knowledge
            new Cue(1, 1.5, 2.0, p("explain|interpret|illustrate|classif|elaborate|understand|demonstrate|describe|define|identify|compute|calculate"),
                    "demonstrates command of core engineering/science fundamentals (Bloom: Remember/Understand)"),
            new Cue(1, 0.8, 2.0, p("appl(y|ication)|utili[sz]e|implement|use\\b|make use|select"),
                    "applies engineering fundamentals to a concrete problem (Bloom: Apply)"),
            // PO2 - Problem analysis
            new Cue(2, 2.6, 3.2, p("analy[sz]|evaluat|diagnos"),
                    "requires breaking a problem into parts and reasoning from first principles (Bloom: Analyze/Evaluate)"),
            new Cue(2, 1.8, 2.6, p("examine|infer|distinguish|assess"),
                    "requires reasoning about a problem and distinguishing between alternatives (Bloom: Analyze)"),
            new Cue(2, 0.8, 1.6, p("compare|compar|problem|performance|complexit"),
                    "involves comparing alternatives or studying problem behaviour"),
            // PO3 - Design / development of solutions
            new Cue(3, 2.6, 3.2, p("design|develop|creat|build|prototyp|architect"),
                    "requires designing or developing a system, circuit, algorithm or solution (Bloom: Create)"),
            new Cue(3, 1.8, 2.6, p("formulat|recommend"),
                    "requires formulating or recommending a solution (Bloom: Create)"),
            new Cue(3, 0.8, 1.6, p("model|solution|real[- ]?world|real[- ]?life|user[- ]centric|innovati"),
                    "links the work to solution development for practical needs"),
            // PO4 - Investigations
            new Cue(4, 1.8, 3.0, p("measure|experiment|verif|test|hypothes|investigat|data collection|collect"),
                    "involves experimentation, measurement or data-driven investigation"),
            new Cue(4, 1.0, 2.0, p("performance|statistic|simulat|characteri[sz]|parameters|probab|regression|classification|clustering|visuali[sz]ation"),
                    "uses measured/derived parameters or statistical evidence to draw conclusions"),
            // PO5 - Tool usage
            new Cue(5, 1.6, 3.0, p("simulat|hardware description|hdl|software|tool|java|python|matlab|programm|controller|microcontroller|fpga|code|coding|algorithm|machine learning|deep learning|visuali[sz]ation|programmable|sensors?|actuators?"),
                    "uses modern engineering/IT tools, languages or platforms"),
            // PO6 - Engineer and the world
            new Cue(6, 1.8, 3.0, p("societ|communit|stakeholder|health|safety|environment|nature|social|harmony|life and profession"),
                    "considers societal, health, safety or environmental impact"),
            new Cue(6, 0.8, 1.6, p("real[- ]?life|real[- ]?world|human being"),
                    "connects engineering work to real-life context"),
            // PO7 - Ethics
            new Cue(7, 2.6, 3.2, p("ethic|integrity|trust|respect|professional conduct|responsib|value inputs|human values|values and skills"),
                    "addresses professional ethics, values and responsibility"),
            // PO8 - Team work
            new Cue(8, 1.8, 3.0, p("team|collaborat|group|leader|stakeholder|relationship|community|project"),
                    "involves working with others or in a team/stakeholder setting"),
            // PO9 - Communication
            new Cue(9, 2.6, 3.2, p("communicat|present|pitch|summari[sz]|report|document|stakeholder|deck"),
                    "requires communicating findings or solutions to an audience"),
            // PO10 - Project mgmt & finance
            new Cue(10, 2.6, 3.2, p("business|entrepreneur|venture|value proposition|customer|market|minimum viable|cost|financ|manage"),
                    "involves planning, business/financial thinking or management of a project"),
            new Cue(10, 0.8, 1.6, p("project|pitch|startup"),
                    "involves planning/delivering a project"),
            // PO11 - Lifelong learning
            new Cue(11, 1.2, 2.4, p("select appropriate|innovative|independent|self|new technolog|emerging|learn|recommend|real[- ]?world|real[- ]?life"),
                    "needs independent selection/learning of suitable methods and technologies"),
            new Cue(11, 1.0, 2.0, p("design thinking|thinking|prototype|innovat|entrepreneur"),
                    "encourages creative, self-directed learning")
    );

    private static final Set<String> NON_TECHNICAL_TAGS = Set.of("VEC", "AEC", "EEM", "PROJECT");

    public List<Suggestion> suggest(String coText, String courseType) {
        Map<Integer, Double> score = new HashMap<>();
        Map<Integer, List<String>> reasons = new HashMap<>();
        Map<Integer, LinkedHashSet<String>> matched = new HashMap<>();

        // Technical-content baseline for engineering courses.
        String type = courseType == null ? "" : courseType.toUpperCase(Locale.ROOT);
        boolean technical = NON_TECHNICAL_TAGS.stream().noneMatch(type::contains);
        if (technical) {
            score.merge(1, 1.0, Double::sum);
            reasons.computeIfAbsent(1, k -> new ArrayList<>())
                    .add("the course content is core engineering subject matter");
        }

        // Accumulate per-PO contributions: each cue is capped, and each PO is capped overall below.
        for (Cue cue : CUES) {
            Matcher m = cue.pattern().matcher(coText);
            LinkedHashSet<String> hits = new LinkedHashSet<>();
            while (m.find()) hits.add(m.group(1).toLowerCase(Locale.ROOT));
            if (hits.isEmpty()) continue;
            double add = Math.min(cue.cap(), cue.weight() * hits.size());
            score.merge(cue.po(), add, Double::sum);
            reasons.computeIfAbsent(cue.po(), k -> new ArrayList<>()).add(cue.reason());
            matched.computeIfAbsent(cue.po(), k -> new LinkedHashSet<>()).addAll(hits);
        }

        List<Suggestion> out = new ArrayList<>();
        for (Map.Entry<Integer, Double> e : score.entrySet()) {
            double s = Math.min(e.getValue(), 3.5);
            int strength = s >= 2.5 ? 3 : s >= 1.6 ? 2 : s >= 0.9 ? 1 : 0;
            if (strength == 0) continue;
            int cueCount = reasons.getOrDefault(e.getKey(), List.of()).size();
            int confidence = (int) Math.min(95, Math.round(35 + 14 * s + (cueCount >= 2 ? 5 : 0)));
            out.add(new Suggestion(e.getKey(), strength, confidence,
                    justification(e.getKey(), strength, reasons.get(e.getKey()), matched.get(e.getKey()))));
        }
        out.sort(Comparator.<Suggestion>comparingInt(Suggestion::strength).reversed()
                .thenComparing(Comparator.comparingInt(Suggestion::confidence).reversed())
                .thenComparingInt(Suggestion::poNumber));
        return out.size() > 4 ? new ArrayList<>(out.subList(0, 4)) : out;
    }

    private String justification(int po, int strength, List<String> reasons, Set<String> matched) {
        String level = strength == 3 ? "High" : strength == 2 ? "Medium" : "Low";
        StringBuilder sb = new StringBuilder(level).append(" alignment with PO").append(po).append(": the CO ");
        if (reasons == null || reasons.isEmpty()) {
            sb.append("is expected to contribute to this outcome.");
        } else {
            sb.append(String.join("; and ", reasons)).append('.');
        }
        if (matched != null && !matched.isEmpty()) {
            sb.append(" Matched cues: ").append(String.join(", ", matched)).append('.');
        }
        return sb.toString();
    }
}
