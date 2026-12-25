"""Static learning aid, not a judge or production evaluator. Standard library only.

Run: python experiments/06-generation-evaluation/learning_example.py
Semantic labels below are supplied by hand to make the arithmetic inspectable.
"""

import json


def ratio(numerator, denominator):
    return numerator / denominator if denominator else None


def completeness(fact_decisions):
    # Each entry is one annotation; all conjuncts must be covered to mark it True.
    return ratio(sum(fact_decisions), len(fact_decisions))


def faithfulness(claim_statuses):
    return ratio(claim_statuses.count("supported"), len(claim_statuses))


def forbidden_matches(answer, forbidden):
    # Deliberately naive: misses paraphrases and mishandles negation/quotations.
    return [claim for claim in forbidden if claim.lower() in answer.lower()]


def aggregate(values):
    defined = [value for value in values if value is not None]
    return {"mean": ratio(sum(defined), len(defined)),
            "defined": len(defined), "undefined": len(values) - len(defined)}


if __name__ == "__main__":
    judge_input = {
        "question": "Which contracts are billed?",
        "generatedAnswer": "Active status is required for billing. A late fee of 10 applies.",
        "suppliedContext": "Only Active contracts with configured plans are billed.",
        "requiredFacts": ["Contract must be Active.", "Plan must be configured."],
        "forbiddenClaims": ["A late fee of 10 applies."],
        "expectedAnswerability": "answerable",
    }
    # This is static illustrative output; no model is called by this program.
    judge_output = {
        "facts": [{"index": 0, "covered": True}, {"index": 1, "covered": False}],
        "claims": [{"text": "Active status is required for billing", "status": "supported"},
                   {"text": "A late fee of 10 applies", "status": "unsupported"}],
        "explanation": "One required fact is missing; the fee has no context support.",
    }
    print("Structured input:", json.dumps(judge_input, indent=2))
    print("Static judge output:", json.dumps(judge_output, indent=2))
    complete = completeness([item["covered"] for item in judge_output["facts"]])
    faithful = faithfulness([item["status"] for item in judge_output["claims"]])
    print("Completeness:", complete, "Faithfulness:", faithful)
    print("Missing facts:", [judge_input["requiredFacts"][item["index"]]
                             for item in judge_output["facts"] if not item["covered"]])
    print("Rule-based forbidden matches:", forbidden_matches(
        judge_input["generatedAnswer"], judge_input["forbiddenClaims"]))
    print("Category aggregate example:", aggregate([complete, 1.0, None]))
    print("No factual claims ->", faithfulness([]), "(undefined, not 1)")
    assert complete == 0.5 and faithful == 0.5
    assert faithfulness(["supported", "unsupported", "contradicted"]) == 1 / 3
    assert aggregate([0.5, 1.0, None]) == {"mean": 0.75, "defined": 2, "undefined": 1}
