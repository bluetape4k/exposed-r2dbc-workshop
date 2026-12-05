# Issue #245 Exposed 1.6.1 R2DBC consumer 통합 리뷰

## 범위와 판정

- 대상: `docs/superpowers/specs/2026-12-05-issue-245-exposed-161-r2dbc-consumer-design.md`
  및 `docs/superpowers/plans/2026-12-05-issue-245-exposed-161-r2dbc-consumer-plan.md`
- 설계 SHA-256: `e5143df631ea43b917bc2f1faebf1a4c3b2479176fa8658198158a11784f72f4`
- 계획 SHA-256: `907b16bbeb10ac23b0c309204b5edec6e2969262cd0fdb45e19b3eede9f3ab42`
- 통합 결과: **PASS — P0 0, P1 0, P2 0, P3 0**
- 범위 한계: 아직 fixture/Gradle/CI 실행 전이므로 이 문서는 설계·계획 게이트이며 구현 완료 증거가 아니다.

## 여섯 관점 결과

| 관점 | 결과 | 핵심 근거와 후속 조치 |
|---|---|---|
| Performance | PASS | bounded relation Flow, pool size 2 동시성, backend 직렬화, 5/20분 timeout, benchmark N/A가 명시됨. 추가 수정 없음. |
| Stability | PASS | `withTimeout(10.seconds)`, `cancelAndJoin`, active child/대기 connection cleanup, rollback state와 cancellation 분리, retry cleanup이 명시됨. 추가 수정 없음. |
| Security | PASS | BOM 1.6.1, exact JDBC exclusion, `io.r2dbc:r2dbc-h2` allowlist, checksum/signature, Pbkdf2Hasher, JSON bind/log scan이 명시됨. 추가 수정 없음. |
| Operator/Ops | PASS | `consumer-fixture-r2dbc-dao` exact-head CI job, positive/negative evidence, resolution/checksum artifact, `${{ github.sha }}`·`${{ github.run_attempt }}`와 고정 stage, `dependencyInsight` configuration이 명시됨. 추가 수정 없음. |
| Developer/API | PASS | explicit `noOptIn` source set, `compileNoOptInKotlin`, positive `@OptIn`, `bluetape4kSnapshotVersion`, 허용 R2DBC H2와 exact commands가 명시됨. 실제 task 등록은 구현 단계에서 확인한다. |
| User/caller | PASS (main-session fallback) | 독립 lane의 사용량 제한으로 재실행하지 못했으나 초기 지적을 모두 반영하고 main session에서 README/API boundary, positive/negative 실행법, 개발선 경고를 read-back했다. |

초기 리뷰의 P1/P2/P3는 수정 후 affected lane 재검토 또는 main-session fallback으로 확인했다. architecture 보조 리뷰도 canonical driver 좌표, source set 경계, plan ordering을 PASS로 확인했다.

## 요구사항 추적성

| 요구사항 | 설계 근거 | 계획 근거 | 검증 증거 |
|---|---|---|---|
| Exposed 1.6.1 및 DAO alias | catalog/BOM, PR #298 SHA, selected graph | Task 3 | dependency graph/insight |
| Bluetape R2DBC DAO consumer | published DAO, newSuspend, relation Flow, attach/update | Task 5 | H2/PostgreSQL lifecycle tests |
| opt-in boundary | positive `@OptIn`, no-opt-in source/task와 expected diagnostic | Task 1/2 | positive exit 0, negative exit non-zero |
| caller-owned lifecycle | pool size 2, barrier, cancellation, rollback, pool reuse | Task 5 | bounded concurrency/cleanup evidence |
| Spring API boundary | DTO repository와 Entity DAO 비교/비혼합 | Task 5/6 | 한영 README와 graph test |
| producer integrity | `bluetape4kSnapshotVersion`, timestamped metadata, checksum/signature | Task 1/2 | resolution report, verification metadata, CI artifact |

## Writer gate (SPW-01~05)

- **SPW-01 PASS:** consumer/producer 소유권, 개발선, fixture와 module 독자를 구분했다.
- **SPW-02 PASS:** source set/task, coordinates, command, expected exit, timeout, retry와 rollback을 명시했다.
- **SPW-03 PASS:** Korean terminology audit 결과 `findings=0`.
- **SPW-04 PASS:** API/opt-in/lifecycle/producer 요구사항을 spec section과 plan task에 연결했다.
- **SPW-05 PASS:** `git diff --check`, placeholder scan, artifact naming와 resolution command read-back을 완료했다.

## 구현 전 남은 검증

- producer의 실제 2.2.0-SNAPSHOT metadata/timestamped POM/.module/JAR availability
- standalone fixture의 positive compile/run, no-opt-in expected failure, exact graph/checksum
- crypt/JSON/DAO/Spring targeted RED→GREEN 및 H2/PostgreSQL/full CI
- 실제 GitHub Actions fixture job과 artifact read-back

현재 단계 상태: **DONE — 설계·계획 리뷰 게이트 PASS; 구현은 승인 후 진행 대기**.
