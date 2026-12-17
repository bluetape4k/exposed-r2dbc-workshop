# Exposed 1.6.1 R2DBC MySQL Vector consumer fixture

[English](README.md) | 한국어

이 standalone fixture는 게시된
`bluetape4k-exposed-mysql8:2.2.0-SNAPSHOT` adapter와 Exposed `1.6.1`을
사용하여 R2DBC 애플리케이션이 MySQL 9+의 고정 길이 embedding을 저장하고
조회하는 방법을 보여준다. workshop 루트 빌드와 분리했으므로
published-coordinate consumer 경계를 검증한다.

## 검증하는 계약

- `Table.mysqlVector(name, dimensions)`가 transaction을 열지 않고 native
  `VECTOR(dimensions)` column을 등록한다.
- `suspendTransaction`이 고정 길이와 nullable `FloatArray`를 저장하고
  transaction이 닫히기 전에 결과 Flow를 materialize한다.
- 현재 asyncer R2DBC MySQL driver는 native `VECTOR` 결과를 `UNKNOWN` codec으로
  노출하므로, 조회는 MySQL의 `VECTOR_TO_STRING` projection을 사용해 서버가
  제공하는 text 형식을 명시적으로 파싱한다. 저장은 게시된 native VECTOR
  column type을 그대로 사용한다.
- 진행 중인 write가 취소되면 rollback되고 caller의 `R2dbcDatabase`를
  다시 사용할 수 있다.
- Exposed의 게시된 SQL builder를 사용해 DDL과
  `DISTANCE(..., 'COSINE')` expression을 검증한다.
- dimension이 다른 값은 R2DBC 실행 전에 실패한다.
- published graph에는 Exposed `1.6.1` R2DBC, MySQL R2DBC driver와 MySQL
  adapter만 포함되고, JDBC·DAO·Oracle·MariaDB·PostgreSQL artifact는
  거부한다.

production API와 capability guard는
[bluetape4k-exposed#1007](https://github.com/bluetape4k/bluetape4k-exposed/issues/1007)에
구현되어 있다. 이 fixture는
[exposed-r2dbc-workshop#250](https://github.com/bluetape4k/exposed-r2dbc-workshop/issues/250)의
R2DBC 예제다. Oracle과 `pgvector`는 의도적으로 지원 범위에서 제외한다.

## 실행

기본 테스트는 Docker 없이 lazy registration과 unsupported-context guard를
검증한다.

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-vector test \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

MySQL 9 통합 lane은 명시적으로 순차 실행한다. 기본 image는 `mysql:9.0`이며
`MYSQL_VECTOR_IMAGE`로 바꿀 수 있다.

```bash
MYSQL_VECTOR_RUN=true \
  ./gradlew -p consumer-fixtures/exposed-161-r2dbc-vector cleanTest test \
  --dependency-verification=strict --no-daemon --no-configuration-cache
```

test는 transaction 내부에서 모든 Flow를 collect하고 container가 정지하기
전에 등록된 database를 닫는다. credential이나 connection URL을 출력하지
않는다. 결정론적인 SQL 생성 검증에는 원격 HeatWave endpoint가 필요하지
않으며, capability별 실제 query는 별도의 보안된 test 환경에서만 제공하도록
의도적으로 비활성화했다.

## Graph와 provenance 검증

```bash
./gradlew -p consumer-fixtures/exposed-161-r2dbc-vector assertPublishedGraph \
  --dependency-verification=strict --no-daemon --no-configuration-cache
python3 consumer-fixtures/exposed-161-r2dbc-vector/scripts/verify_upstream_provenance.py \
  --root consumer-fixtures/exposed-161-r2dbc-vector/scripts
```

graph assertion은 fail-closed로 동작하고 JDBC/R2DBC-DAO 유입을 거부한다.
사전 공개 coordinate는 고정 manifest와 signer trust file로 pin하고, Maven
Central dependency는 Gradle verification metadata로 보호한다. 검토 없이
verification metadata를 갱신하지 않는다.
