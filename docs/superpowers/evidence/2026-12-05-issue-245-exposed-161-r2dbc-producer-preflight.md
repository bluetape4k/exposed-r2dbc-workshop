# Issue #245 R2DBC producer 사전 점검

- 측정 시각: 2026-12-05 (Asia/Seoul)
- 대상 저장소: `central.sonatype.com/repository/maven-snapshots`
- 확인 방법: Context Mode `fetch`를 사용한 metadata 및 published-coordinate HTTP 상태 확인

## Metadata

- `io.github.bluetape4k:bluetape4k-dependencies`: HTTP 200, latest `2.2.0-SNAPSHOT`, timestamp `2.2.0-20261202.055158-7`
- `io.github.bluetape4k.exposed:bluetape4k-exposed-bom`: HTTP 200, timestamp `2.2.0-20261205.020646-12`
- `io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc-dao`: HTTP 200, timestamp `2.2.0-20261205.020646-6`
- producer snapshot publish run: `47464703576`, head `77fa554a5d02f089df630d09836a78d1e1a4eb1c`, conclusion `success`
- 중앙 catalog alias source PR #298 commit: `d9ad1af37d20545fa97af1c0d01ec05542a92e77`

## Published coordinate probe

metadata가 가리키는 timestamped POM/module/JAR와 `.sha256` sidecar는 모두 HTTP
200이고, `.asc` signature도 HTTP 200이다.

| 좌표 | POM SHA-256 | module SHA-256 | JAR SHA-256 |
|---|---|---|---|
| `bluetape4k-dependencies:2.2.0-20261202.055158-7` | `df5de41f1465d61926bcc0e953e05f9167ff9532c9a990f7d7a46c98c538d0c8` | `91fa9797f5432e51f15f8fcc1071da1d94322da3f13a5d2cddba46a90271dace` | 해당 없음 |
| `bluetape4k-exposed-bom:2.2.0-20261205.020646-12` | `fafef6d13c2a3e6f2abf0ca2990235c9dac5036955c55feb33c98fa74f2b5a51` | `1471dada41a53e571f6c8d1c00ab088bae03c44608909631a0be2e5766ca816c` | 해당 없음 |
| `bluetape4k-exposed-r2dbc-dao:2.2.0-20261205.020646-6` | `e14a3f9b3a5bd8c579e8bd90bc16726fe158b91315124eb0db98cb8bbf718323` | `ef8c7ca0c0c1d76c506aa19bf3d1b8f67c6fe291668d07b28d6853dc76d5d596` | `cc973b8e67a1911b17593078033353250a515df3c0715298f96c7e9ed7c51a65` |

## 판정

R2DBC producer preflight는 이제 통과했다. 표준 `2.2.0-SNAPSHOT` 자체가 아니라
metadata가 지정한 timestamped coordinate를 `bluetape4kSnapshotVersion`과
resolution report에 대조하여 fixture를 재개한다. checksum은 Central sidecar를
대조해 기록하고, 메타데이터에 없는 coordinate를 추측하지 않는다.

