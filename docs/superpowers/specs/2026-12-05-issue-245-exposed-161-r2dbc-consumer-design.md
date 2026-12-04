# Issue #245 Exposed 1.6.1 R2DBC/DAO 소비자 검증 설계

## 목표

exposed-r2dbc-workshop#245는 JetBrains Exposed 1.6.1 R2DBC와 experimental DAO API,
그리고 bluetape4k-exposed-r2dbc-dao published coordinate를 실제 소비자 경로에서
검증한다. 공용 Exposed/Bluetape development-line catalog를 갱신하는 전역
변경이므로 전체 workshop compile/test/detekt를 완료 조건으로 포함하고,
published coordinate와 opt-in 경계는 standalone fixture에서 별도로 증명한다.

## 현재 근거

- gradle/libs.versions.toml의 exposed는 1.4.0이고 jetbrains-exposed-bom은
  별도 1.5.0이라 version drift가 있다.
- 중앙 catalog PR #298의 immutable source commit은
  d9ad1af37d20545fa97af1c0d01ec05542a92e77이며 exposed 1.6.1과
  exposed-dao-r2dbc alias를 제공한다.
- 개발선 consumer는 bluetape4k-dependencies 2.2.0-SNAPSHOT과
  https://central.sonatype.com/repository/maven-snapshots/를 사용한다.
- r2dbc-postgresql 1.1.1.RELEASE는 유지해야 한다.

## 대안과 결정

| 대안 | 결정 |
|---|---|
| 새 advanced module | settings/CI/diagram 면적이 consumer 검증 범위를 넘어 기각 |
| 기존 module만 확장 | published graph와 experimental negative 경계를 증명하지 못해 불충분 |
| 기존 module 확장 + 전역 migration + standalone fixture | **선택** |
| 중앙 producer API를 workshop에서 보정 | producer/consumer 소유권이 섞여 기각 |

## 선택한 설계

1. catalog의 exposed와 jetbrains-exposed-bom을 1.6.1로 맞추고
   bluetape4k-dependencies를 2.2.0-SNAPSHOT으로 정렬한다. root
   build.gradle.kts의 api, implementation, testImplementation에
   org.jetbrains.exposed:exposed-bom:1.6.1 platform을 명시하여 모든
   org.jetbrains.exposed:* configuration의 selected version이 1.6.1인지
   fail-closed로 확인한다. r2dbc-postgresql 1.1.1.RELEASE는 변경하지 않는다.
2. versionless alias를 추가한다.
   - jetbrains-exposed-dao-r2dbc = org.jetbrains.exposed:exposed-dao-r2dbc
   - exposed-r2dbc-dao = io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc-dao
   alias와 version source는 PR #298 commit 및 provider BOM에서만 온다.
3. crypt/json module에 Hasher truth table과 injection parameter regression을
   추가한다.
   - nullable 값은 null을 왕복한다.
   - Hashed 재할당은 encoded value를 변경하지 않는다.
   - BCrypt strength가 달라도 encoded cost metadata를 사용한 verification
     결과를 검증하며 strength 불일치를 항상 실패한다고 가정하지 않는다.
   - algorithm, pepper, encoded-format 변경은 hasher provenance에 따른
     truth table로 기록한다. cross-column Hashed는 자동 변환/rehash하지 않고
     source/target policy가 일치할 때만 애플리케이션이 대입한다.
   - apostrophe, quote, backslash, newline 및 "' OR 1=1 --" payload를
     prepared parameter로 조회하고 raw stringLiteral을 사용하지 않는다.
     generated SQL에 payload literal이 없고 bind placeholder가 존재한다는
     assertion을 둔다.
   - plaintext, encoded hash, SQL credential이 로그/실패 assertion에 없음을
     test appender scan으로 확인한다.
4. 06-advanced/07-exposed-r2dbc-custom-entities에서 published DAO 소비자를
   검증한다.
   - caller-owned R2dbcDatabase의 ExposedR2dbcDaoSupport.withTransaction 안에서
     newSuspend로 parent/child를 생성한다.
   - parent relation Flow는 cardinality를 최대 2로 고정하고 transaction 안에서
     toList와 count를 실행한다. 대량 결과는 count 또는 bounded query만 사용한다.
   - 다음 transaction에서 attach와 change tracking update를 수행한다.
   - transaction 밖에서 Flow/Entity를 collect하지 않는다.
   - 동일한 caller-owned R2dbcDatabase와 pool size 2를 공유하는 두 transaction을
     CompletableDeferred barrier로 겹치게 실행한다. barrier await, 두 child의
     종료, 후속 pool 재사용 전체를 `withTimeout(10.seconds)` 안에서 실행하고,
     timeout/실패 시 `cancelAndJoin`으로 child를 정리했으며 active child와
     대기 connection이 남지 않았음을 assertion한다. 두 transaction이 barrier를
     통과한 사실과 서로 다른 connection/transaction 식별 결과를 assertion하고,
     둘이 종료된 뒤 후속 transaction이 같은 pool을 재사용하는지 확인한다.
   - Flow collection cancellation과 예외 후 rollback을 별도로 검증한다.
     rollback 경로는 baseline row를 별도 transaction에서 만든 뒤 예외
     transaction이 변경한 row와 삽입한 tentative row가 다음 transaction에서
     원상태/부재로 확인되는지 assertion한다. cancellation 경로는 rollback
     assertion과 섞지 않고 pool 반환과 후속 transaction 재사용을 별도로
     확인한다.
5. Spring repository module은 direct published DAO aliases를 test scope로
   선언하여 DTO/Spring repository와 JetBrains Entity DAO 타입 경계를 graph에서
   확인한다. 두 API를 하나의 repository 계약으로 문서화하지 않는다. 한영
   README에는 DTO 중심 `ExposedR2dbcRepository`와 Entity 중심 DAO의 ownership,
   transaction boundary, 사용 목적 비교표와 서로 대체/혼합하지 않는
   unsupported boundary를 함께 기록한다.
6. consumer-fixtures/exposed-161-r2dbc-dao를 root settings에 포함하지 않는
   standalone Gradle build로 추가한다. Maven Central과 central portal snapshots
   만 허용하고 mavenLocal(), project(...), includeBuild와 substitution을
   금지한다. fixture는 org.jetbrains.exposed:exposed-dao-r2dbc:1.6.1과
   io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc-dao를 provider BOM으로
   해석한다. `bluetape4kSnapshotVersion` property가 BOM과
   `bluetape4k-exposed-r2dbc-dao`의 모든 개발선 coordinate에 사용되고,
   metadata가 가리키는 timestamped version과 이 property/resolution report의
   값이 일치하는지 확인한다. R2DBC H2는 허용된
   `io.r2dbc:r2dbc-h2`만 사용하고 `com.h2database:h2`는 금지한다. graph에는
   exposed-dao-r2dbc가 포함되고 exposed-dao, exposed-jdbc,
  exposed-migration-r2dbc, exposed-migration-jdbc, 그리고 다음 JDBC 좌표:
  `com.h2database:h2`, `org.postgresql:postgresql`, `com.mysql:mysql-connector-j`,
  `org.mariadb.jdbc:mariadb-java-client`, `com.microsoft.sqlserver:mssql-jdbc`,
  `com.oracle.database.jdbc:ojdbc11`, local project artifact가 없음을 좌표로
  검사한다.
7. 같은 fixture에 positive `ExperimentalR2dbcDaoApi` compile/run과 no-opt-in
   negative source를 둔다. `noOptIn` source set과 등록된
   `compileNoOptInKotlin` task는 Exposed opt-in compiler argument를 넣지 않고,
   positive source만 `@OptIn(ExperimentalR2dbcDaoApi::class)` 또는 동일한
   명시적 compiler option을 사용한다. negative compile은 annotation을 제거한
   뒤 해당 `ExperimentalR2dbcDaoApi` diagnostic과 non-zero exit로 실패해야
   한다.

## Hasher truth table과 migration 경계

Hasher는 encoded value만 보존하고 provenance를 자동으로 복구하지 않는다.
consumer는 source/target column policy를 확인한 뒤에만 Hashed를 대입한다.

| 입력/정책 | 기대 결과 | 조치 |
|---|---|---|
| 같은 BCrypt algorithm, cost만 다름 | 원래 plaintext의 matches는 true; encoded cost가 검증에 사용됨 | 필요 시 application policy로 rehash를 판정하고 자동 변환하지 않음 |
| algorithm 또는 pepper tag 불일치 | false 또는 지원하지 않는 tag를 controlled false로 매핑 | old verifier 성공 후 새 hasher로 교체하는 migration만 허용 |
| malformed/unknown encoded format | false; secret과 함께 예외를 로그하지 않음 | fail-closed, 원문을 저장하거나 출력하지 않음 |
| cross-column policy 불일치 | 대입 거부 | provenance/policy ID 확인 전 Hashed를 대입하지 않음 |
| DelegatingPasswordEncoder migration | old verifier matches 성공 시에만 새 hash 기록 | 한 transaction에서 replace하고 old 값은 다시 출력하지 않음 |

algorithm/pepper 행은 deterministic tagged Hasher test double로
policy/provenance를 검증하고, 실제 `Pbkdf2Hasher`도 test-only low iterations로
같은 secret 성공과 secret 변경 실패를 검증한다. low iterations는 테스트 비용을
낮추기 위한 값이며 production 권장값을 대체하지 않는다. BCrypt 행은 실제
BCryptHasher로 검증한다. Hasher에 rehash API를 추가하거나 Tink MAC을 변환하지
않는다. 1.6.0 encoded value의 cross-version 호환성은 별도 provenance fixture
없이는 주장하지 않는다.

## Producer availability와 무결성 선행 게이트

consumer 변경 전에 catalog SHA d9ad1af37d20545fa97af1c0d01ec05542a92e77,
2.2.0-SNAPSHOT metadata, timestamped POM, Gradle module metadata와 필요한 JAR를
HTTP로 확인한다. metadata만 200이고 timestamped artifact가 404이면 중단한다.
선택된 timestamp는 fixture property와 version-controlled Gradle verification-
metadata.xml에 고정한다. 최초 checksum은 central repository의 upstream
checksum 또는 서명과 대조한 뒤 저장하며 단순 TOFU를 허용하지 않는다.
POM/.module/JAR의 SHA-256을 docs/superpowers/evidence에도 보존하고 fixture는
strict mode로 재실행한다. preflight와 fixture compile/run이 통과한 뒤에만
기존 workshop module을 변경한다.

## 검증 계약

- producer preflight → standalone positive/negative fixture → H2 targeted test →
  영향 module compile/test → PostgreSQL Testcontainers 순서로 실행한다.
- PR exact-head CI에는 root build와 분리된 `consumer-fixture-r2dbc-dao` job을
  둔다. job은 positive graph/compile/test와 no-opt-in expected failure를
  실행하고, selected timestamp, resolution report, checksum, diagnostic, test
  XML을 `consumer-fixture-${{ github.sha }}-${{ github.run_attempt }}-r2dbc-{positive-graph|positive-compile|positive-test|negative-compile|resolution|checksum}`
  이름으로 업로드한다. stage 집합은 위 이름으로 고정하고 retry는
  `github.run_attempt`를 증가시켜 artifact를 덮어쓰지 않는다.
- 각 backend는 --max-workers=1로 하나씩 실행하고 최대 1회 retry만 허용한다.
  첫 실패, retry-green, skip/unsupported를 별도 기록하며 fixture compile/run
  timeout은 5분, full-suite와 각 Testcontainers backend timeout은 20분이다.
- requested/selected graph, DAO 좌표 exclusion, opt-in diagnostic, checksum,
  test XML, cancellation/rollback/pool reuse, log scan, git diff --check와
  한영 README parity를 evidence로 보존한다.
- 이 작업은 production API와 helper를 변경하지 않는 consumer 검증이므로
  throughput/allocation benchmark SLA는 N/A다. bounded concurrency는 lifecycle
  회귀 증거이며 성능 수치가 아니다.

## 실패 모드와 중단/복구

| 실패 모드 | 탐지 증거 | 중단 지점 | 복구/재실행 |
|---|---|---|---|
| catalog SHA/DAO alias 또는 2.2.0-SNAPSHOT artifact 미게시 | metadata/POM/.module/JAR status와 checksum | producer gate 직후 | consumer source를 건드리지 않고 producer/repository를 다시 확인 |
| Exposed BOM alignment 실패 | selected graph에 1.6.1 이외가 존재 | graph assertion 직후 | root platform/catalog를 수정하고 affected graph를 재실행 |
| JDBC DAO가 R2DBC graph에 유입 | exact exposed-dao/exposed-jdbc coordinate assertion | fixture verification | alias/dependency scope를 고친 뒤 positive fixture 재실행 |
| no-opt-in compile이 통과 | `compileNoOptInKotlin`의 expected diagnostic과 non-zero exit 불일치 | negative fixture 단계 | source set/compiler option 경계를 고친 뒤 양쪽 fixture 재실행 |
| 개발선 timestamp/resolution 불일치 | `bluetape4kSnapshotVersion`과 resolution report/verification metadata 불일치 | producer gate 직후 | producer metadata를 다시 확인하고 fixture property/checksum을 갱신 |
| standalone fixture CI job 미실행 | exact-head workflow에 fixture graph/negative evidence가 없음 | PR CI gate | workflow job과 artifact upload를 복구한 뒤 exact-head CI 재실행 |
| Flow cancellation/exception 후 pool 재사용 실패 | bounded barrier/child cleanup, closed connection, rollback state, 후속 transaction 결과 | DAO lifecycle 단계 | materialization/attach/rollback 순서를 수정하고 H2 test 재실행 |
| backend/container 실패 | DB 이름, 원시 exception, Docker 상태와 retry 결과 | 해당 backend | 기능 실패와 환경 skip을 분리하고 최대 1회 재시도 |
| secret/hash/log 노출 | application/SQL appender scan | crypt/json 단계 | 출력 제거 후 targeted test와 diff audit 재실행 |

local project dependency, JDBC DAO import, production helper, Tink MAC 변환으로
우회하지 않는다. rollback은 catalog/BOM → standalone fixture → module tests/docs
순서로 수행하며 중앙 dependencies repository는 별도 PR 경계를 유지한다.

## 완료 조건

- catalog/root Exposed BOM과 Bluetape development-line reference가 1.6.1 및
  2.2.0-SNAPSHOT 계약과 일치하고 PostgreSQL driver는 그대로다.
- crypt, JSON, newSuspend, relation Flow, attach, cancellation/rollback,
  caller-owned lifecycle와 bounded concurrency에 실행 가능한 regression test가 있다.
- standalone fixture의 positive compile/run, no-opt-in negative diagnostic,
-  checksum과 exact DAO inclusion/exclusion이 통과하고 exact-head CI artifact가
  보존된다.
- full compile/test/detekt와 H2/PostgreSQL evidence가 exact head에서 통과하고
  retry/skip 원인이 분리된다.
- Fixes #245 PR이 catalog SHA, producer availability, fixture, graph와 full-suite
  결과를 연결한다.
