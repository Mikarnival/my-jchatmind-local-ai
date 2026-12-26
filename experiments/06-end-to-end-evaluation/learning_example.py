"""Static labels and hand-written judgments: no model calls or third-party packages."""
import json


def coverage(expected, retrieved, supplied):
    expected, retrieved, supplied = map(set, (expected, retrieved, supplied))
    return {
        "retrieval_recall": len(expected & retrieved) / len(expected) if expected else None,
        "context_coverage": len(expected & supplied) / len(expected) if expected else None,
        "missing_at_retrieval": sorted(expected - retrieved),
        "retrieved_but_omitted": sorted((expected & retrieved) - supplied),
    }


def diagnose(labels, judge):
    signals = []
    if labels["missing_at_retrieval"]:
        signals.append("RETRIEVAL_LABEL_MISS (suspected cause; alternative evidence may exist)")
    if labels["retrieved_but_omitted"]:
        signals.append("CONTEXT_EVIDENCE_LOSS (confirmed label loss; semantic loss unproven)")
    if judge.get("error") or not judge.get("valid"):
        return signals + ["EVALUATION_FAILURE", "UNKNOWN answer quality"]
    if judge.get("unsupported_claims"):
        signals.append("UNSUPPORTED_GENERATION (judge-dependent)")
    if judge.get("incorrect_answer"):
        signals.append("GENERATION_QUALITY_CONCERN (judge-dependent)")
    if judge.get("appropriate_abstention"):
        signals.append("SUCCESSFUL_ABSTENTION (judge-dependent)")
    return signals or ["NO_ISSUE_DETECTED (not proof of correctness)"]


examples = [
    ("A: covered and correct", ["BR-02"], ["BR-02"], ["BR-02"], {"valid": True}),
    ("B: missing label, alternative evidence possible", ["BR-02"], ["CL-02"], ["CL-02"], {"valid": True}),
    ("C: evidence lost during packing", ["BR-02"], ["CL-01", "BR-02"], ["CL-01"], {"valid": True}),
    ("D: complete labels, incorrect answer", ["BR-02"], ["BR-02"], ["BR-02"], {"valid": True, "incorrect_answer": True}),
    ("E: unsupported assertion", ["BR-02"], ["BR-02"], ["BR-02"], {"valid": True, "unsupported_claims": True}),
    ("F: invalid judge", ["BR-02"], ["BR-02"], ["BR-02"], {"valid": False, "error": "Invalid JSON"}),
    ("G: out of scope", [], ["BR-02"], ["BR-02"], {"valid": True, "appropriate_abstention": True}),
]

if __name__ == "__main__":
    for name, expected, retrieved, supplied, judge in examples:
        labels = coverage(expected, retrieved, supplied)
        print(name)
        print(json.dumps({**labels, "diagnostics": diagnose(labels, judge)}, indent=2))
    print("Label coverage is deterministic; static judge labels illustrate semantics, not measured LLM accuracy.")
