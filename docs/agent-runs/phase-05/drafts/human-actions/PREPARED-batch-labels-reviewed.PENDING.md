# Reviewed-label CSV — PENDING

DRAFT — NOT APPROVED. Status: PENDING. No CSV is created here.

Reason: the final expanded 200-pair batch does not exist. The current batch is subject to one planned regeneration after data expansion, and expansion has not been approved. Creating an empty template now would be misleading.

Trigger to prepare it: the orchestrator announces the final hashed batch after expansion, one regeneration, and fresh review. Then the orchestrator copies the final `batch-labels-template.csv` header and pair IDs and leaves all label and reviewer fields empty.

Destination when ready: `modules/entity-resolution/review-queue/batch-labels-reviewed.csv`

Read first: [PREPARED-labeling-instructions.md](PREPARED-labeling-instructions.md).
