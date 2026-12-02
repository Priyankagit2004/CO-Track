export interface BloomInfo {
  level: string;
  label: string;
}

const BLOOM_RULES: { level: string; label: string; verbs: RegExp }[] = [
  { level: "L6", label: "Create", verbs: /\b(create|design|develop|formulate|construct|invent|propose|build|architect)\b/i },
  { level: "L5", label: "Evaluate", verbs: /\b(evaluate|assess|select|justify|critique|validate|judge|recommend|appraise)\b/i },
  { level: "L4", label: "Analyze", verbs: /\b(analyze|analyse|examine|compare|contrast|differentiate|investigate|test|debug|diagnose)\b/i },
  { level: "L3", label: "Apply", verbs: /\b(apply|implement|solve|use|execute|demonstrate|calculate|compute|simulate|operate)\b/i },
  { level: "L2", label: "Understand", verbs: /\b(explain|describe|summarize|discuss|classify|interpret|illustrate|recognize|outline)\b/i },
  { level: "L1", label: "Remember", verbs: /\b(define|list|state|recall|identify|name|memorize|repeat)\b/i },
];

export function detectBloom(description: string): BloomInfo {
  const text = (description ?? "").trim();
  if (!text) return { level: "L2", label: "Understand" };

  // 1. Check the opening verb of the CO statement first (most COs start with their target Bloom verb).
  const firstWordMatch = text.match(/^[A-Za-z]+/);
  if (firstWordMatch) {
    const firstWord = firstWordMatch[0];
    for (const rule of BLOOM_RULES) {
      if (rule.verbs.test(firstWord)) {
        return { level: rule.level, label: rule.label };
      }
    }
  }

  // 2. Otherwise find whichever Bloom verb appears earliest in the sentence.
  let earliestIndex = Number.POSITIVE_INFINITY;
  let earliestRule: { level: string; label: string } | null = null;

  for (const rule of BLOOM_RULES) {
    const match = rule.verbs.exec(text);
    if (match && match.index < earliestIndex) {
      earliestIndex = match.index;
      earliestRule = { level: rule.level, label: rule.label };
    }
  }

  return earliestRule ?? { level: "L2", label: "Understand" };
}