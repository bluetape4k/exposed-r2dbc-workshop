# 이슈 #250 설계 명세: Exposed 1.6.1 R2DBC MySQL Vector consumer fixture

## 결정 요약

`exposed-r2dbc-workshop`에
`consumer-fixtures/exposed-161-r2dbc-vector` standalone fixture를 추가한다.
fixture는 게시된 Exposed 1.6.1 R2DBC API와
`bluetape4k-exposed-mysql8:2.2.0-SNAPSHOT`만 소비하며, JDBC artifact가
runtime/compile graph에 유입되지 않음을 fail-closed로 검증한다.

사용자 승인인 “계획대로 #286/#250부터 진행해”를 이 설계의 실행 승인으로
기록한다. 이 이슈는 production #1007 adapter의 R2DBC 소비자 경계를
검증하는 예제이며, production 구현을 다시 만들지 않는다.

## 문제와 현재 근거

- #250은 MySQL 9.0+ native `VECTOR`를 `suspendTransaction` 안에서 사용하고
  Flow materialization, cancellation/resource cleanup, published graph를
  설명하는 R2DBC consumer를 요구한다.
- production API는 JDBC/R2DBC 공통 Exposed core transaction context의
  `currentTransactionOrNull()`를 사용하므로 R2DBC `R2dbcTransaction`에서도
  `MysqlVectorSupport` guard가 동작한다.
- table 등록은 transaction 밖에서 가능하지만 column type의 SQL, binding,
  result decoding과 distance rendering은 활성 MySQL 9+ transaction이
  필요하다.
- R2DBC test는 `suspendTransaction(db = database)` 경계 안에서만 Exposed
  query와 Flow를 수집하고, 취소 후 다음 transaction이 같은 caller-owned
  database/pool을 재사용하는지 확인해야 한다.

## 대안 검토

| 대안 | 장점 | 기각/채택 이유 |
| --- | --- | --- |
| 기존 R2DBC DAO fixture에 vector 테스트를 합침 | 재사용되는 설정이 많음 | DAO opt-in/관계 Flow와 Vector capability를 섞고 graph 의도가 흐려진다. 기각 |
| JDBC fixture를 R2DBC에서 호출 | 구현이 짧음 | JDBC driver와 Exposed JDBC가 R2DBC consumer에 섞여 issue 계약을 위반한다. 기각 |
| **새 standalone R2DBC vector fixture** | R2DBC-only graph, suspend/Flow lifecycle, published boundary를 독립 검증 | **채택** |

## 범위와 계약

### 포함

1. `consumer-fixtures/exposed-161-r2dbc-vector` settings/build와 published
   graph/provenance 검사.
2. `Exposed161R2dbcVectorConsumerTest`.
   - transaction 밖 lazy table 등록과 guard 실패.
   - MySQL 9 R2DBC 연결의 `VECTOR(3)` 고정/nullable insert/select/update.
   - `selectAll().toList()` 및 Flow 수집이 transaction 안에서 완료되는지
     확인.
   - wrong dimension의 즉시 실패.
   - cancellation이 진행 중 transaction을 취소하고 다음 transaction이
     caller-owned pool을 재사용하는지 확인.
   - `DISTANCE` SQL generation과 HeatWave capability branch.
3. README.md/README.ko.md의 신규 사용자용 설명, `suspendTransaction`와
   Flow lifecycle 예제, 실행/skip 조건, MySQL 전용 범위.

### 명시적 제외

- Oracle, PostgreSQL pgvector, MariaDB, MySQL 8 이하.
- R2DBC DAO API/Entity 변경, JDBC bridge, production source 변경.
- HeatWave capability가 없는 환경에서 실제 `DISTANCE()` 결과 강제.
- workshop 루트에 fixture를 project dependency로 include하는 것.

## 테스트와 lifecycle

- 기본 테스트는 Docker 없이도 graph와 no-transaction guard를 검증한다.
- MySQL integration은 `MYSQL_VECTOR_RUN=true`에서만 활성화하고
  `MYSQL_VECTOR_IMAGE` 기본값은 `mysql:9.0`이다. Testcontainers의 typed
  `MySQLContainer`가 server를 소유하고, R2DBC `ConnectionFactory`와
  `R2dbcDatabase`는 테스트가 생성·종료한다.
- 모든 DB 연산은 `suspendTransaction(db = database)` 안에서 수행한다.
  Flow는 transaction이 닫히기 전에 `toList`/`collect`한다.
- cancellation 테스트는 `CompletableDeferred` readiness gate와 bounded
  timeout을 사용하며 fixed sleep을 사용하지 않는다. 취소 후 rollback과
  다음 transaction의 성공을 관찰한 뒤 pool/database를 한 번만 닫는다.
- R2DBC MySQL driver는 `io.asyncer:r2dbc-mysql:1.4.1`을 사용한다. fixture
  graph에는 `exposed-jdbc`, `mysql-connector-j`, R2DBC DAO bridge 및 Oracle/
  PostgreSQL driver가 없어야 한다.

## 수용 기준과 DoD

- [ ] standalone fixture가 published coordinate만으로 resolve된다.
- [ ] graph assertion이 JDBC artifact/driver 유입을 거부한다.
- [ ] guard/lazy registration 테스트가 통과한다.
- [ ] `MYSQL_VECTOR_RUN=true`의 MySQL 9 R2DBC integration에서 DDL,
      round-trip, nullable, update, dimension mismatch가 통과한다.
- [ ] Flow 수집은 transaction 내부에서 끝나고 cancellation 이후 다음
      transaction이 재사용된다.
- [ ] capability branch의 조건·미실행 사유·secret redaction이 문서화된다.
- [ ] README EN/KO parity, strict provenance, `git diff --check`, targeted
      compile/test와 final checklist가 통과한다.

## 7-Tier 설계 자체 점검

| 관점 | 결과 |
| --- | --- |
| 정확성/계약 | PASS — #1007 API와 Exposed 1.6.1 R2DBC transaction을 직접 소비 |
| 실패/경계 | PASS — no transaction, dialect/version, dimension mismatch 분리 |
| 수명주기 | PASS — Flow-before-close, cancellation gate, caller-owned cleanup |
| 보안/진단 | PASS — report/log에 credential 미기록 |
| 호환성/그래프 | PASS — R2DBC-only published graph, JDBC 금지 목록 |
| 테스트/문서 | PASS — guard, integration, Flow/cancellation, EN/KO README |
| 운영/회귀 | PASS — strict provenance와 sequential heavy lane 명시 |

통합 결과: **PASS**, P0/P1 미해결 0건. 독립 human review는 단일 개발자
lane의 live PR subgate에서 `N/A`로 기록하되, 설계 관점·exact-head·CI
검증은 유지한다.

## 참고

- `bluetape4k-exposed` issue #1007 및 PR #1020
- `exposed-r2dbc-workshop` issue #250
- Exposed 1.6.1 R2DBC `suspendTransaction`/Flow API
