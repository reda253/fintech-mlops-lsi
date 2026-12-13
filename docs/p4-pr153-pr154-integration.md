# P4 integration review for PR153 / PR154

Refs #40, #41, #42, #43, #44, #45. Review date: 13 December 2026.
This is a read-only merge preview, not integration of either unmerged PR.

## Verified references

| Reference | Observed SHA / state |
|---|---|
| P4 / PR152 | c5ea6869db0076bfe27a1e7f10e5bbcb329a02c2, pushed, open Draft; 22 successful checks / two dispatch-only skips |
| main | 3c6fe6703f2c52f6182f7d8a0ebf6229ec1ad974; already an ancestor of P4 |
| PR153 notification | fc28ed9df6fec17bc9f5095b23bddc9d2eb443d6, open/unmerged; 17 successful checks; Omar/Basma approved |
| PR154 audit | 382b1e078bf16a34041310dc2a5fb68803ade21a, open/unmerged; 17 successful checks; Omar approved |

The branch was fetched and git ls-remote confirmed the full c5ea686 SHA on
origin/p4-gitops-ha-rollback. There was nothing newer on main to integrate.
Do not label a docs update as synchronization with PR153/154 before both merge.

## Actual conflict previews

Fetched pull-request heads into origin/pr-153 and origin/pr-154. Used
`git merge-tree --write-tree --messages` for each pair. This creates only
unreferenced Git objects; it does not checkout/merge a branch or modify a PR.

- P4 + PR153: exit 0, clean preview.
- P4 + PR154: exit 0, clean preview.
- PR153 + PR154: exit 1, genuine content conflict in docs/decisions.md.

Only docs/decisions.md overlaps each service PR and P4. P4 changes D24 and appends
its clarification; PR153 inserts D63/D64 after D62, while PR154 inserts D65/D66
at the same location. The service PRs' source changes do not overlap P4's files.
Resolve their competing insertion by retaining ALL four distinct rows in order
D63, D64, D65, D66, while retaining P4's D24 wording/clarification and every other
decision. No renumbering, deletion or unrelated source change is needed.
This resolution must occur in the authorized PR/main integration flow, not by
silently importing unmerged service code into P4 now.

Private raw merge previews and API snapshots: output/p4-sync-20261213/.
An unapplied candidate and patch there retain D63-D66 exactly once and every
existing P4 line. During this check, strict UTF-8 decoding also found one legacy
0x97 byte in P4's D24 clarification heading. Only that character is corrected
to a UTF-8 em dash; the decision's wording and all other bytes are preserved.
No service source or unmerged decision rows are added to the feature branch.

## Cross-component compatibility review

- PR153 retains service port 8085 and existing DB, RabbitMQ and JWKS variables.
  Its live fanout uses the same AMQP path already allowed by the prepared network
  policies. The 15-second SSE heartbeat and ContextClosedEvent completion fit
  the existing 20-second Spring graceful shutdown setting; they do not require
  session affinity, public internal routes or weaker network permissions.
- PR154 retains port 8086, runtime audit_user/migrator separation and the audit
  schema. D65's event_id idempotency aligns with the existing aggregate SQL
  evidence query. D66 tests the actual restricted application role; P4 must keep
  the existing SQL/grants and never adopt an ownerless superuser restore.
- P4 PostSync requests `/api/v1/audit?entityId=...` as ADMIN and reads content
  entries' type/entityId. PR154's controller and AuditEventResponse provide those
  fields with the same names; the new filtering/sort clarifications do not change
  that request. The service PR introduces the endpoint the PostSync needs, but
  old shared images do not become capable merely because source is merged.

These are source/manifest observations, not combined runtime integration proof.
After both merges, publish/review a current application inventory, then rerun
the relevant PostSync, image build/scan and CI tests on the synchronized HEAD.
Do not relax a failing audit E2E gate while waiting for the right image.

## Safe synchronization and final-review gates

1. Read both PR merged flags again, fetch origin, and verify clean tracked state
   plus the current remote P4 SHA. Keep unrelated output/tmp/migration notes.
2. On p4-gitops-ha-rollback only, integrate origin/main with a normal merge. No
   rebase/force-push and no direct main update. Preserve both service histories
   and all P4 paths. Stop on unexpected source/ownership changes.
3. Resolve only actual conflicts, retaining D24 and D63-D66. Review git diff
   against the pre-merge P4 commit and origin/main, including the merge result.
4. Run relevant validations and normal fast-forward feature push, verifying the
   remote branch has not moved. Verify all CI on the NEW HEAD; old checks do not
   substitute for integration tests.
5. Keep PR152 Draft until the publication, rollback activation, secret/backup,
   deployment authorization and runtime acceptance gates are genuinely resolved.

No new PR, merge, environment/ruleset change, publication, shared rollout or
disruptive experiment was performed by this review. The README P4 section now
documents the implementation and explicit gaps for issue45; demonstration and
measured campaign results remain outstanding.
