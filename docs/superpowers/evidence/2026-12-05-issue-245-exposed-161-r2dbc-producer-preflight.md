# Issue #245 R2DBC producer 사전 점검

- 측정 시각: 2026-12-05 (Asia/Seoul)
- 대상 저장소: `central.sonatype.com/repository/maven-snapshots`
- 확인 방법: Context Mode `fetch`를 사용한 metadata 및 published-coordinate HTTP 상태 확인

## Metadata

- `io.github.bluetape4k:bluetape4k-dependencies`: HTTP 200, latest `2.2.0-SNAPSHOT`, `lastUpdated=20261202101226`
- `io.github.bluetape4k.exposed:bluetape4k-exposed-r2dbc-dao`: HTTP 200, latest `2.2.0-SNAPSHOT`, `lastUpdated=20261203231929`
- 두 metadata 모두 `<snapshotVersions>` 또는 timestamped artifact coordinate를 제공하지 않는다.

## Published coordinate probe

아래 표준 `2.2.0-SNAPSHOT` coordinate는 모두 HTTP 404였다.

- `bluetape4k-dependencies`의 `.pom`, `.module`
- `bluetape4k-exposed-r2dbc-dao`의 `.pom`, `.module`, `.jar`

## 판정

metadata가 존재한다는 사실만으로는 Gradle consumer가 해석할 POM/module/JAR와 checksum을 증명할 수 없다. 따라서 Issue #245의 standalone consumer fixture, catalog/module 변경, verification metadata 생성은 timestamped published artifact와 checksum이 확인될 때까지 중단한다. 메타데이터에 없는 coordinate를 추측하여 신뢰 파일을 생성하지 않는다.

