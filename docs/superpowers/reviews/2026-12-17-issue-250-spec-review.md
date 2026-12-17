# 이슈 #250 설계 리뷰

- 대상: `docs/superpowers/specs/2026-12-17-issue-250-mysql-vector-consumer-design.md`
- 기준: 현재 `origin/develop`, `bluetape4k-exposed` #1007 production API, Exposed 1.6.1 R2DBC API
- 리뷰 방식: performance, stability, security, operator/ops, developer/API,
  user/caller 여섯 관점과 main-session integration
- writer gate: SPW-01~05 PASS (Korean technical register, source traceability,
  final read-back)

| 관점 | 근거 확인 | 결과 | 필요한 조치 |
| --- | --- | --- | --- |
| performance | MySQL container와 integration은 `MYSQL_VECTOR_RUN` opt-in, heavy lane은 순차 | PASS | 없음 |
| stability | `suspendTransaction` 경계, Flow-before-close, readiness gate와 bounded timeout, cancellation 후 재사용, 단일 cleanup 소유가 명시됨 | PASS | 없음 |
| security | report redaction, explicit HeatWave env, R2DBC-only graph와 local substitution 금지가 명시됨 | PASS | 없음 |
| operator/ops | 기본/opt-in matrix, driver/version 고정, strict provenance, 실패 분류·재현 명령을 제공 | PASS | 없음 |
| developer/API | #1007 public adapter와 Exposed 1.6.1 R2DBC transaction context를 근거로 하며 JDBC bridge를 제외 | PASS | 없음 |
| user/caller | `suspendTransaction`, Flow lifecycle, cancellation, MySQL-only/Oracle·pgvector 제외를 EN/KO 문서에서 설명 | PASS | 없음 |

## 통합 판정

모든 관점이 application-owned `R2dbcDatabase`/pool과 transaction-owned Flow를
분리했다. JDBC fixture 재사용을 거부하고 R2DBC-only graph를 별도 고정한
결정은 #250 요구와 일치한다. 새 scope 결정을 요구하는 finding은 없다.

| Priority | 상태 |
| --- | --- |
| P0 | 0 |
| P1 | 0 |
| P2/P3 | 0 |

**Step 2-R: PASS**
