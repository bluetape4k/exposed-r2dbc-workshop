# 게시 좌표 R2DBC DAO 고급 consumer를 고정할 때의 교훈

## 배경

Issue #252는 Exposed `1.6.1`의 R2DBC DAO Entity API를 workshop root project가
아닌 published-coordinate consumer에서 확인하는 작업이었다. root catalog는 아직
다른 Exposed/Bluetape 버전을 가리키므로, catalog를 전역으로 올리는 대신
standalone fixture를 확장했다.

## 결정

1. production `ExposedR2dbcRepository`가 노출하는 API를 실제 Entity와 relation
   `Flow`로 소비한다.
2. `findByIds`/`forIds`, update callback, `reload` flush, cancellation rollback을
   한 caller-owned transaction 경계에서 검증한다.
3. pool은 테스트가 소유할 때만 닫고, 애플리케이션 소유 `R2dbcDatabase` lifecycle을
   adapter가 빼앗지 않는지 확인한다.
4. H2를 빠른 기본 경로로 유지하되 PostgreSQL은 환경 변수로 켜지는 순차 테스트로
   분리한다. skip은 별도 증거로 기록하고 다른 DB의 green으로 치환하지 않는다.
5. dependency graph와 controlled negative compile을 함께 유지하여 JDBC DAO가
   몰래 유입되거나 experimental API opt-in이 사라지는 회귀를 막는다.

## 결과

H2 기본 suite 5개가 통과했고, PostgreSQL gated contract도 임시 PostgreSQL 17
컨테이너에서 단독 통과했다. graph의 `R2DBC_DAO_FORBIDDEN`은 빈 목록이며,
`compileNoOptInKotlin`은 `ExperimentalR2dbcDaoApi` 진단과 함께 의도적으로
실패한다. English/Korean fixture README는 같은 실행 계약과 provenance 주의를
설명한다.

## 재사용 규칙

- snapshot을 갱신할 때는 먼저 현재 timestamped POM/module/JAR와 Central sidecar를
  대조하고, 그 다음에만 Gradle verification metadata를 갱신한다.
- Central `.sha256`가 없는 직접 선택 artifact는 SHA-1 sidecar와 pinned PGP key를
  검증하는 별도 스크립트에 등록한다. 단순 TOFU refresh를 provenance로 부르지 않는다.
- 환경 의존 DB 테스트는 `EnabledIfEnvironmentVariable` 등으로 명시적인 gate를
  만들고, skip·실패·재시도를 각각 기록한다.
- 다음 ID 전략 후보는 이 fixture에 합치지 않고 독립 consumer 예제로 유지한다.
