"""Standard-library companion. Run: python experiments/06-retrieval-evaluation/metrics_learning.py

Input: expected section labels, ranked chunks (lists of labels), positive K.
Processing: count relevant chunks; union their expected labels; find first hit.
Output: precision, recall, hit and reciprocal rank, plus covered/missing labels.
No database, model, Maven integration, or third-party packages are involved.
"""


def evaluate(expected, ranked_chunks, k):
    if k <= 0:
        raise ValueError("K must be positive")
    expected = set(expected)
    if not expected:
        return dict(precision=None, recall=None, hit=None, rr=None,
                    covered=[], missing=[], complete=None)
    covered, relevant_count, first_rank = set(), 0, None
    for rank, labels in enumerate(ranked_chunks[:k], start=1):
        overlap = expected & set(labels)
        if overlap:
            relevant_count += 1
            covered |= overlap  # Union avoids counting a section twice.
            if first_rank is None:
                first_rank = rank
    return dict(precision=relevant_count / k, recall=len(covered) / len(expected),
                hit=float(relevant_count > 0), rr=1 / first_rank if first_rank else 0.0,
                covered=sorted(covered), missing=sorted(expected - covered),
                complete=covered == expected)


def macro_average(results, metric):
    values = [row[metric] for row in results if row[metric] is not None]
    return sum(values) / len(values) if values else None


if __name__ == "__main__":
    examples = [
        ("partial + duplicate A", ["A", "B"], [["X"], ["A"], ["A"], ["B"]]),
        ("one chunk, both sections", ["A", "B"], [["A", "B"]]),
        ("no evidence returned", ["C"], []),
        ("out of scope", [], [["X"], ["Y"]]),
    ]
    results = []
    for name, expected, ranking in examples:
        row = evaluate(expected, ranking, 3)
        results.append(row)
        print(name, "->", row)
    for metric in ("precision", "recall", "hit", "rr"):
        label = "MRR" if metric == "rr" else "Mean " + metric
        print(label, "=", macro_average(results, metric))

    # Hand calculations: first example P=2/3, R=1/2, Hit=1, RR=1/2.
    assert results[0]["precision"] == 2 / 3
    assert results[0]["recall"] == 1 / 2
    assert results[0]["rr"] == 1 / 2
    assert results[1]["precision"] == 1 / 3  # Fewer than K results; denominator is still K.
    assert results[1]["recall"] == 1
    assert macro_average(results, "rr") == (1 / 2 + 1 + 0) / 3
