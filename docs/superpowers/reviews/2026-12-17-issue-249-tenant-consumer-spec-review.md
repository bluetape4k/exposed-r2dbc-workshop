# Issue #249 설계 명세 통합 리뷰

## 대상과 판정

- 대상 명세: `docs/superpowers/specs/2026-12-17-issue-249-tenant-consumer-design.md`
- 연계 명세: `exposed-workshop`의 issue #285 설계 명세
- 설계 선택: 기존 connection-factory-per-tenant module 확장
- 최종 판정: **PASS**
- 잔여 P0/P1/P2/P3: **0/0/0/0**

## 리뷰 provenance

- 독립 계약 리뷰: native `code-reviewer` lane `/root/tenant_spec_critic`
- 한국어·독자성 리뷰: native `writer` lane `/root/tenant_spec_writer`
- 통합 리뷰: leader가 SPW-01~05와 six perspectives를 재검토
- 단일 maintainer lane의 사람 리뷰: `N/A (single-developer lane)`

초기 리뷰의 P1/P2는 다음과 같이 명세에 반영했다.

1. `TenantRoutingConnectionFactory` class와 primary bean은 유지하되
   `setDefaultTargetConnectionFactory`를 제거하고 context 없는 `create()`를
   실패시킨다.
2. `exposed-consumer = 1.6.1`, `2.2.0-SNAPSHOT` BOM/tenant adapter의 정확한
   TOML 좌표와 `enforcedPlatform`을 명시하고, selected graph의 허용·금지 집합을
   고정했다.
3. registry의 `Mono<Void>` close signal을 Spring `destroyMethod`에 맡기지 않고
   `TenantR2dbcResourceLifecycle`의 `DisposableBean.destroy()`에서
   `closeSuspending()`으로 30초 동안 완료를 기다린다.
4. borrowed/owned 테스트를 module test fixture로 확정하고,
   `PostgreSQLTenantR2dbcResourceContractTest.kt`, `TestDB.POSTGRESQL`,
   `-PuseDB=POSTGRESQL`을 명시했다.

## SPW 체크

| 항목 | 결과 | 근거 |
|---|---|---|
| SPW-01 목적·대상·독자 | PASS | #249/#285/#1003/#1006 URL과 consumer 흐름 |
| SPW-02 현재 근거 | PASS | 기존 registry, routing factory, executor, test 경로 |
| SPW-03 범위·비목표 | PASS | 새 module/production adapter/Ktor/Oracle 제외 |
| SPW-04 실패·복구 | PASS | fallback, 개발선 dependency graph, ownership, cancellation, close |
| SPW-05 호환성·완료 기준 | PASS | API 보존과 의도적인 fallback semantics 변경을 분리 |

## Six perspectives

| 관점 | 결과 | 확인 내용 |
|---|---|---|
| 행위/계약 | PASS | context → registry → database → transaction exact flow |
| 데이터/상태 | PASS | tenant별 H2와 PostgreSQL contract, A/B isolation |
| 운영/수명주기 | PASS | closeSuspending await, timeout, cancellation, pool reuse |
| 보안/경계 | PASS | missing/unknown fail-closed, global/default DB 금지 |
| 호환성/API | PASS | producer ABI 보존, module-local version alignment |
| 개발자/caller | PASS | 정확한 TOML, task, test file, 두 locale README 링크 |

## Fresh verification

- `git diff --check`: PASS
- `audit-korean-terms.mjs --json` 대상 명세: findings 0건
- 실제 config/executor/test/README 경로 및 issue URL 존재 확인: PASS
- 코드 변경 없음: compile/test/ABI 실행은 구현 계획 단계로 유보

## 결론

설계 명세는 구현 계획을 작성할 수 있는 상태다. 사용자 명세 승인 후
dependency preflight, RED 테스트, lifecycle GREEN 구현, H2/PostgreSQL 순차
검증을 포함한 상세 계획으로 진행한다.
