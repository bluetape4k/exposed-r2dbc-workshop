# #251 R2DBC DAO ID 전략 consumer 예제 설계

## 문제와 범위

custom-entities lesson은 R2DBC DSL의 ID 생성만 보여 주고, published
`bluetape4k-exposed-r2dbc-dao:2.2.0-SNAPSHOT`의 ID wrapper를 실제 consumer가
`newSuspend`, 조회, 관계, Flow, 정렬로 사용하는 계약은 검증하지 않는다. Issue
[#251](https://github.com/bluetape4k/exposed-r2dbc-workshop/issues/251)을 위해
이미 Exposed 1.6.1과 snapshot 좌표를 고정한
`consumer-fixtures/exposed-161-r2dbc-dao`를 확장한다.

root lesson은 DSL 예제로 유지하고 published fixture를 DAO consumer의 단일
실행 경계로 삼는다. 새 artifact나 root catalog 분기는 만들지 않는다.

## 선택한 접근

1. fixture 테스트에 `KotlinUuidEntity`, `JavaUuidEntity`, KSUID/KSUID-millis,
   Snowflake, ULID, Base62 entity wrapper를 선언한다.
2. H2 R2DBC에서 `newSuspend`/`findById`/`forIds`/삭제와 Kotlin UUID parent-child
   관계 Flow를 검증하고, `selectAll().orderBy(...)`로 저장된 ID의 DB 정렬을
   확인한다.
3. `R2DBC_POSTGRESQL_URL`가 제공된 경우 같은 wrapper 집합을 하나의 순차
   contract로 실행한다. caller-owned database/pool 수명과 기존 cleanup을
   유지한다.
4. fixture와 custom-entities 모듈의 English/Korean README에 DSL와 published
   DAO 경계를, JDBC counterpart/#287 링크 및 exact 실행 명령과 함께 기록한다.

## 거부한 대안

- root `06-advanced/07-exposed-r2dbc-custom-entities`에 DAO dependency를 직접
  추가: root catalog의 Exposed 버전과 published 1.6.1 contract가 달라져
  consumer graph 검증을 약화시키므로 거부한다.
- production wrapper를 복사하거나 새 adapter를 작성: #1008 production API의
  소비자 검증이 목적이므로 중복 구현을 만들지 않는다.
- PostgreSQL을 H2와 병렬로 실행: 공유 DB 상태와 Testcontainers 충돌을 피하기
  위해 기존 sequential gate를 따른다.

## 실패 모드와 대응

- `ExperimentalR2dbcDaoApi` opt-in 누락은 fixture의 의도된 API 경계이므로
  파일 수준 opt-in으로만 해결하고 no-opt-in negative compile은 유지한다.
- Flow를 transaction 밖에서 수집하면 connection lifecycle 오류가 발생할 수
  있으므로 모든 relation/forIds Flow를 transaction 안에서 materialize한다.
- PostgreSQL 환경이 없으면 해당 gate는 명시적 skip으로 남기고 H2 green을
  PostgreSQL 통과로 보고하지 않는다.

## 수용 기준

- H2 R2DBC에서 wrapper별 생성·조회·관계·Flow·삭제·정렬이 실행된다.
- 전용 PostgreSQL URL에서 같은 contract가 순차 실행된다.
- published graph가 JDBC DAO/driver를 포함하지 않고 strict provenance가
  유지된다.
- English/Korean README가 같은 consumer 경계와 JDBC counterpart 링크를
  제공한다.
