# P4 source integration — 19 December 2026

This checkpoint prepares PR #152 for the explicitly authorized source merge.
It authorizes no publication, shared deployment, migration or experiment.

## Preserved contributions

The synchronization target is main c959777 (full SHA recorded in the PR),
including #153/#154, #155, frontend #156, controller mirror #158 and Maven
reliability #159 (which superseded closed #157). Application source, ML models,
experimental results, the Maven version/checksum and merged frontend work are
preserved. Local and remote P4 histories were joined, with backup refs, so the
feature branch can be pushed normally without rewriting teammate commits.

Eight competing controller recipe files retain main's frozen-input versions,
including Go1.27.5, the OS/module locks and the corrected Dex entrypoint. The
only publisher is main's mirror-images.yml. P4's older, unmerged
publish-controllers.yml is retired rather than adding a second publication path.
Historical laboratory values and review-only publication evidence are retained.

The mirror integrity/archive tests removed during #159's conflict resolution
are restored in CI. Scan-summary tests remain in the existing controller test
group; the bounded Maven retry test runs once. Docker Hub authentication,
Sonar's pinned setup-java, Java max-parallel2 and all security thresholds remain.
No scanner ignore, disabled test or protection bypass is introduced.

## Validation scope

53 targeted local tests pass: mirror/lock guards9, source extraction3, P4
manifest wiring7, Docker Hub trust/wiring7, Maven retry7 and controller evidence/
policy/redaction20. The first sandboxed Bash run was rejected by Windows MSYS
access controls; the unchanged suite passes outside that sandbox. Actionlint
and staged diff checks pass. These are integration checks, not new capacity,
chaos, application deployment or controller rebuild evidence.

Previously successful HA, rollback, MLflow and image validations are reused.
The synchronized PR HEAD must independently pass its normal remote workflows,
including SonarCloud, Gitleaks, Trivy and isolated P4 CI. Their results and the
resulting main SHA are reported in the PR after completion, not predicted here.

## Source merge versus activation

Merging runs ordinary CI; it does not dispatch mirror-images.yml, install
controllers, apply manifests or activate rollback. Publication remains manual,
current-main/Reda-only and all four HIGH/CRITICAL pre-scans precede every push.
Argo's retained16 HIGH findings still block publication; Redis, Sealed Secrets
and corrected Dex have retained clean local scans. No new dependency upgrade or
full controller rebuild is started during this synchronization.

D24 dispatch remains fail-closed unless its explicit enable flag, allowed actor,
protected environment, strict revision-check rule and reviewed rollback PR all
satisfy policy. Shared adoption and private credentials need separate approval.
The unexecuted shared capacity/chaos campaigns are delivery tasks, not prerequisites
for integrating this gated source. Issues #40–#45 are not closed by this merge.
