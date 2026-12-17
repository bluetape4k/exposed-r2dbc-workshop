# 이슈 #250 구현 계획: R2DBC MySQL Vector consumer fixture

## 선행 조건

- 설계 명세: `docs/superpowers/specs/2026-12-17-issue-250-mysql-vector-consumer-design.md`
- 사용자 승인: “계획대로 #286/#250부터 진행해”
- production API: `io.github.bluetape4k.exposed:bluetape4k-exposed-mysql8:2.2.0-SNAPSHOT`
- 기준: Exposed 1.6.1, Kotlin/JDK 25, `io.asyncer:r2dbc-mysql:1.4.1`,
  MySQL `mysql:9.0`

## 작업 순서

### 1. R2DBC-only fixture 골격과 graph guard

- 생성: `consumer-fixtures/exposed-161-r2dbc-vector/settings.gradle.kts`,
  `build.gradle.kts`.
- Exposed core/r2dbc, `bluetape4k-exposed-mysql8`, R2DBC MySQL driver,
  assertions/coroutine test와 Testcontainers MySQL을 명시한다.
- `exposed-jdbc`, `mysql-connector-j`, R2DBC DAO bridge, PostgreSQL/Oracle
  driver를 forbidden 목록으로 고정한다.
- 기존 R2DBC standalone fixture의 published graph 검증 구조를 재사용하되
  vector direct/selected coordinate를 요구한다.

### 2. RED 테스트 작성

- 생성: `src/test/kotlin/consumer/Exposed161R2dbcVectorConsumerTest.kt`.
- `suspendTransaction(db = database)`를 모든 DB 경계로 사용하고,
  `selectAll().toList()`/Flow를 transaction 안에서 수집한다.
- guard/lazy registration, MySQL round-trip/nullable/update, dimension
  mismatch, distance SQL generation과 cancellation/reuse 테스트를 추가한다.
- `runSuspendIO`, `CompletableDeferred`, `withTimeout`, 실제
  `CancellationException`을 사용한다. fixed sleep이나 `runBlocking`은
  사용하지 않는다.
- 검증: 골격을 완성하기 전 compile/test를 실행해 public vector package와
  fixture 부재의 RED 증거를 확보한다.

### 3. GREEN 구현과 resource lifecycle

- typed `MySQLContainer`를 한 번 소유하고 R2DBC URL을 host/port로 생성한다.
- 테스트가 생성한 `R2dbcDatabase`/pool만 `finally`에서 닫고 caller-owned
  resource를 중복 close하지 않는다.
- cancellation 후 rollback과 후속 transaction 성공을 확인한 다음 cleanup
  한다. Flow는 transaction 종료 이후 재수집하지 않는다.
- capability report는 image/버전만 기록하고 secret을 redaction한다.

### 4. README와 실행 matrix

- 생성: `README.md`, `README.ko.md`.
- R2DBC `suspendTransaction`/Flow 예제, cancellation lifecycle,
  `MYSQL_VECTOR_RUN`/HeatWave 조건, MySQL-only 범위, graph/provenance 명령을
  EN/KO parity로 설명한다.
- diagram은 추가하지 않는다. fixture가 API/lifecycle 중심의 작은 소비자
  예제이므로 diagram checklist는 N/A로 기록한다.

### 5. 검증과 증적

- 순서: repository self-test → graph online/provenance → compile → 기본
  guard test → MySQL R2DBC integration(순차) → `git diff --check`.
- strict dependency verification과 no-daemon/no-configuration-cache를
  고정한다.
- Flow/cancellation 실패는 먼저 lifecycle/driver 원인을 분류하고, 단순
  재시도로 통과한 결과를 코드 증거로 승격하지 않는다.
- receipt에 plan/red/green/docs/review 증거를 기록하고 exact-head pre-PR
  검사를 수행한다.

## 파일별 결과

| 파일 | 결과 |
| --- | --- |
| `settings.gradle.kts` | standalone published repository 설정 |
| `build.gradle.kts` | R2DBC-only graph/provenance, 순차 테스트 |
| `src/test/.../Exposed161R2dbcVectorConsumerTest.kt` | suspend/Flow/vector lifecycle |
| `README.md`, `README.ko.md` | EN/KO 실행·범위 문서 |
| `gradle/verification-metadata.xml` | strict dependency 증적 |

## 완료 조건

모든 작업은 계획된 RED 증거를 확인한 뒤 최소 GREEN 구현으로 전환하며,
published graph·compile·guard·integration·lifecycle·문서가 모두 fresh
evidence를 가질 때만 완료로 표시한다.
