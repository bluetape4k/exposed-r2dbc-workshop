# Issue #245 Exposed 1.6.1 R2DBC/DAO 소비자 fixture 증거

## 범위와 판정

- 대상: `exposed-r2dbc-workshop` Issue #245, standalone published-coordinate
  consumer fixture
- Exposed: `1.6.1`
- Bluetape 개발선: `2.2.0-SNAPSHOT`
- fixture 경로: `consumer-fixtures/exposed-161-r2dbc-dao`
- 판정: **Task 1 및 Task 2의 실행·graph·positive/negative API 계약은 통과**했으나,
  중앙 저장소의 일부 외부 artifact에 SHA-256 sidecar가 없어 계획의 중앙 checksum
  gate에서 **BLOCKED**이다. 따라서 root catalog/module/CI 변경(Task 3 이후)은 시작하지
  않는다.

## Producer provenance

다음 published 좌표를 HTTP 200으로 확인했다.

| 좌표 | timestamped publication | SHA-256 |
|---|---|---|
| `io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc-dao:2.2.0-SNAPSHOT` | `2.2.0-20261205.020646-6` | POM `e14a3f9b3a5bd8c579e8bd90bc16726fe158b91315124eb0db98cb8bbf718323`; module `ef8c7ca0c0c1d76c506aa19bf3d1b8f67c6fe291668d07b28d6853dc76d5d596`; JAR `cc973b8e67a1911b17593078033353250a515df3c0715298f96c7e9ed7c51a65` |
| `io.github.bluetape4k.exposed:bluetape4k-exposed-bom:2.2.0-SNAPSHOT` | `2.2.0-20261205.020646-12` | POM `fafef6d13c2a3e6f2abf0ca2990235c9dac5036955c55feb33c98fa74f2b5a51`; module `1471dada41a53e571f6c8d1c00ab088bae03c44608909631a0be2e5766ca816c` |
| `io.github.bluetape4k:bluetape4k-dependencies:2.2.0-SNAPSHOT` | `2.2.0-20261202.055158-7` | POM `df5de41f1465d61926bcc0e953e05f9167ff9532c9a990f7d7a46c98c538d0c8`; module `91fa9797f5432e51f15f8fcc1071da1d94322da3f13a5d2cddba46a90271dace` |

Producer DAO/BOM sidecar의 SHA-256 응답과 다운로드한 바이트의 SHA-256이 모두
일치했다. catalog 선행 PR은 merged PR #298, SHA
`d9ad1af37d20545fa97af1c0d01ec05542a92e77`이다.

## Fixture 계약

- `settings.gradle.kts`는 Maven Central과 Bluetape Central snapshots만 사용한다.
  `mavenLocal()`, `includeBuild`, project substitution은 없다.
- `bluetape4kSnapshotVersion` 하나가 provider BOM, Exposed BOM, Bluetape DAO
  coordinate를 고정한다.
- `org.jetbrains.exposed:exposed-dao-r2dbc:1.6.1`,
  `org.jetbrains.exposed:exposed-r2dbc:1.6.1`,
  `io.r2dbc:r2dbc-h2:1.1.0.RELEASE`, published Bluetape DAO를 직접 선택한다.
- `com.h2database:h2`는 직접 선언하지 않는다. 공식 `r2dbc-h2` POM의
  compile dependency인 `com.h2database:h2:2.4.240`은 embedded engine edge로
  `r2dbc-h2`가 유일하게 유입하는 것을 graph task가 확인한다.
- positive source는 `ExperimentalR2dbcDaoApi`를 file-level `@OptIn`으로 명시하고,
  `noOptIn` source set은 별도 `compileNoOptInKotlin` task로 검사한다.
- consumer 테스트는 `newSuspend`, relation `Flow`의 transaction 내부 materialize,
  다음 transaction의 `attach`/update, 예외 rollback, caller-owned database 재사용을
  고정한다.

## TDD 및 실행 증거

### RED

구현 전 다음 명령이 `kotlin.NotImplementedError`로 실패했다.

```text
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao test --no-daemon --no-configuration-cache
EXIT=1
Exposed161R2dbcDaoConsumerTest ... FAILED
```

### GREEN

```text
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao cleanTest test \
  assertPublishedGraph --refresh-dependencies \
  --dependency-verification=strict --no-daemon --no-configuration-cache
EXIT=0
BUILD SUCCESSFUL in 22s
R2DBC_DAO_FORBIDDEN=[]
R2DBC_DAO_GRAPH_SIZE=97
```

테스트 XML은 `tests=2`, `failures=0`, `errors=0`, `skipped=0`이다.

### Negative opt-in

```text
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao compileNoOptInKotlin \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
EXIT=1 (expected)
```

진단은 `NoOptInConsumer.kt:10:40` 및 `11:24`에서
`ExperimentalR2dbcDaoApi` opt-in을 요구한다. 따라서 negative gate는 compiler
diagnostic을 확인한 expected non-zero이다.

### Resolution report 및 graph

`dependencies --configuration testRuntimeClasspath`,
`dependencyInsight --dependency bluetape4k-dependencies`,
`dependencyInsight --dependency bluetape4k-exposed-r2dbc-dao`를 모두
`--refresh-dependencies`와 함께 실행했다.

```text
bluetape4k-dependencies -> 2.2.0-SNAPSHOT:20261202.055158-7
bluetape4k-exposed-r2dbc-dao -> 2.2.0-SNAPSHOT:20261205.020646-6
exposed-dao-r2dbc -> 1.6.1
exposed-r2dbc -> 1.6.1
r2dbc-h2 -> 1.1.0.RELEASE
```

graph assertion 출력:

```text
R2DBC_DAO_REQUIRED=io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc-dao:2.2.0-SNAPSHOT,io.github.bluetape4k:bluetape4k-dependencies:2.2.0-SNAPSHOT,io.r2dbc:r2dbc-h2:1.1.0.RELEASE,org.jetbrains.exposed:exposed-dao-r2dbc:1.6.1,org.jetbrains.exposed:exposed-r2dbc:1.6.1
R2DBC_DAO_FORBIDDEN=[]
R2DBC_DAO_R2DBC_H2_DEPS=com.h2database:h2:2.4.240,io.projectreactor:reactor-core:3.8.9,io.r2dbc:r2dbc-spi:1.0.0.RELEASE
```

## Verification metadata 및 중앙 sidecar audit

`consumer-fixtures/exposed-161-r2dbc-dao/gradle/verification-metadata.xml`은
resolved graph에 대한 SHA-256 pin을 보존하며 strict Gradle 실행은 통과했다.
producer DAO/BOM 및 provider BOM, `r2dbc-h2`의 POM/JAR는 중앙 `.sha256` sidecar와
바이트 digest가 일치했다.

그러나 다음 artifact는 바이트와 `.sha1`/`.asc`는 제공하지만 중앙 `.sha256`
sidecar가 HTTP 404이다.

| artifact | `.sha256` | 대체 metadata |
|---|---:|---|
| `com.h2database:h2:2.4.240` JAR | 404 | `.sha1`, `.md5`, `.asc` = 200 |
| `com.h2database:h2:2.4.240` POM | 404 | `.sha1`, `.md5`, `.asc` = 200 |
| `org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin:2.4.0` POM | 404 | `.sha1`, `.md5`, `.asc` = 200 |

따라서 현재 verification metadata는 strict 실행을 재현하지만, 위 항목은
중앙 SHA-256 sidecar와 대조할 수 없어 단순 TOFU를 완전히 배제하지 못한다.
계획의 404 fail-closed 규칙에 따라 이 증거는 BLOCKED이며, 해당 sidecar가
게시되거나 검증 가능한 중앙 checksum/signature 정책이 합의되기 전에는
Task 3(전역 catalog/BOM/module 변경)로 진행하지 않는다.

## 재현 명령

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao cleanTest test assertPublishedGraph \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao compileNoOptInKotlin \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
```
