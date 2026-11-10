Written for: the human architect, who writes and signs any amendment record. Draft text only. Not a record. Not signed.

# Draft narrow amendment: pair labels derived from human-reviewed clusters — DRAFT — NOT APPROVED

This draft does NOT reduce the 200-pair requirement and does NOT change any gate. It only states the conditions under which pair labels derived from a human-annotated cluster could count as evidence in the Phase 5 evaluation. It is needed only if an external human-annotated cluster set (for example WhoIsWho) is chosen. It is not needed for the Medline pairwise set or the Leipzig pairwise set.

## Proposed wording (for the human to edit and sign; takes effect only when signed)

1. Scope: applies only to external evaluation sets whose labels are human annotations of clusters or assignments (not pairwise labels). It does not apply to identifier-derived, automatically derived, or AI-generated labels, which remain excluded.
2. Condition A (human review of the cluster): the source documentation must state that each record assignment was reviewed by a human annotator, with at least the number of annotators and the agreement rule (for example majority voting), recorded from the source's own text. Records: source name, version, paper or documentation section, retrieval date (UTC).
3. Condition B (candidate path): each derived pair must be run through the repository's candidate generation over the same source records, so that the pair is a candidate produced by the resolver's blocking and features, not a pair chosen by the labels. A pair that does not appear in the candidate output is not an evaluation example.
4. Condition C (label derivation): MATCH when both records are in the same human-annotated cluster; NON_MATCH when they are in different clusters under the same name block; UNSURE when either record is unassigned, or when the cluster source marks the assignment as uncertain. The derivation rule and its version are recorded with each pair.
5. Condition D (work-version convention): pairs whose records are separately identified corrections, comments, replies, or separate parts follow the Phase 5 work-version convention, not the cluster; where the cluster source does not mark these cases, the pair is UNSURE.
6. Condition E (traceability): each derived pair records source dataset and version, input path, rule version, output path, cluster identifier, annotation version, the sha256 of the source files used, and the counters (pairs derived, excluded, UNSURE).
7. Condition F (leakage): the split for these pairs groups by cluster. Calibration and held-out assignments are fixed before any metric is computed. No threshold is tuned on held-out pairs.
8. Reporting: these pairs are reported separately from pairs reviewed individually. The final report states the count of cluster-derived pairs and the count of individually reviewed pairs (currently zero), and does not add them together into one number.
9. Not changed by this amendment: the 200-pair requirement, the requirement that gold labels are human-reviewed, the requirement that examples are traceable to source records, and the prohibition on using resolver output or AI labels.
10. Not authorized by this amendment: any download, acquisition, account, payment, cloud action, or label entry. A separate approval record is needed for any acquisition.
11. Signature: Name: ______ Date: ______ Signature: ______ (human only)
