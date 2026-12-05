# Issue #245 Exposed 1.6.1 R2DBC/DAO 소비자 fixture 증거

## 범위와 판정

- 대상: `exposed-r2dbc-workshop` Issue #245, standalone published-coordinate
  consumer fixture
- Exposed: `1.6.1`
- Bluetape 개발선: `2.2.0-SNAPSHOT`
- fixture 경로: `consumer-fixtures/exposed-161-r2dbc-dao`
- 판정: **Task 1 및 Task 2의 실행·graph·positive/negative API 계약과 승인된
  provenance fallback은 통과**했다. 중앙 `.sha256`가 없는 artifact는 SHA-1
  sidecar와 pinned PGP fingerprint 서명을 검증하며, 따라서 Task 3 진입 조건을
  충족한다.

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

다음 artifact는 바이트와 `.sha1`/`.asc`는 제공하지만 중앙 `.sha256` sidecar가
HTTP 404이다.

| artifact | `.sha256` | 대체 metadata |
|---|---:|---|
| `com.h2database:h2:2.4.240` JAR | 404 | `.sha1`, `.md5`, `.asc` = 200 |
| `com.h2database:h2:2.4.240` POM | 404 | `.sha1`, `.md5`, `.asc` = 200 |
| `org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin:2.4.0` POM | 404 | `.sha1`, `.md5`, `.asc` = 200 |

승인된 fallback 정책으로 다음 스크립트를 실행했다.

```text
python3 consumer-fixtures/exposed-161-r2dbc-dao/scripts/verify_upstream_provenance.py
PROVENANCE_OK:h2-2.4.240.jar:mode=sha1+pgp-fallback:sha1=686180ad33981ad943fdc0ab381e619b2c2fdfe5:sha256=29b70e427cc1c40cdc376283adbb0cc62853073797bb5fe5761f81fe73d57ce0:fingerprint=CF6FCDD747FD9C32304B180B58BD11D32974088F
PROVENANCE_OK:h2-2.4.240.pom:mode=sha1+pgp-fallback:sha1=2ba28731af6e903351f1412fdf77319d2b653050:sha256=27af4b7805856b3170d587e0a02caac93d421f875cfc9497dbf5ffd7f3247a4a:fingerprint=CF6FCDD747FD9C32304B180B58BD11D32974088F
PROVENANCE_OK:kotlin-plugin-marker-2.4.0.pom:mode=sha1+pgp-fallback:sha1=f1d2e821875ee932c664fca10aec33faff70f836:sha256=d0bdc80cf58cfe204e21d6e2dbcb5045fccb4797b23ad99afe29b668f99e177f:fingerprint=6F538074CCEBF35F28AF9B066A0975F8B1127B83
UPSTREAM_PROVENANCE_OK:sha256-or-sha1-plus-pgp
```

각 fallback artifact는 version-controlled metadata의 SHA-256 값, 중앙 SHA-1
sidecar, pinned public key의 PGP `.asc` 서명을 모두 통과했다. H2의
미게시 `.module`은 POM/JAR provenance가 검증되는 경우 허용하는 정책으로
명시했으며, artifact가 새로 게시되면 다음 실행에서 다시 확인한다.

이 fallback audit은 fixture가 직접 선택하거나 plugin resolution에 필요한 H2
POM/JAR와 Kotlin marker에만 적용한다. 나머지 transitive graph는 Gradle strict
verification metadata로 고정하며, 각 transitive artifact의 독립 PGP attestation을
주장하지 않는다.

## CI 등록

`.github/workflows/ci.yml`의 `consumer-fixture-r2dbc-dao` job은 Python 3.11로
provenance script를 실행한 뒤 published graph, positive compile/test, controlled
negative opt-in compile을 수행한다. resolution/checksum/diagnostic/test XML은
`github.sha`와 `github.run_attempt`를 포함한 6개 stage artifact로 업로드한다.

정적 workflow 검증:

```text
actionlint .github/workflows/ci.yml
EXIT=0
```

## 재현 명령

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao cleanTest test assertPublishedGraph \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
./gradlew -p consumer-fixtures/exposed-161-r2dbc-dao compileNoOptInKotlin \
  --refresh-dependencies --dependency-verification=strict \
  --no-daemon --no-configuration-cache
python3 consumer-fixtures/exposed-161-r2dbc-dao/scripts/verify_upstream_provenance.py
```
