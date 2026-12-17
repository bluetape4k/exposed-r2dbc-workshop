# Issue #249 R2DBC tenant consumer 구현 계획 리뷰

## 판정

`PASS — published dependency wiring 후 GREEN 단계로 진행 가능`.

이 문서는 승인된 설계 명세와 구현 계획을 대조한 단일 개발자 lane의 inline
review 기록이다. 독립 reviewer lane은 현재 실행에서 결과를 반환하지 않아
완료로 주장하지 않았다.

## 확인 결과

| 관점 | 결과 |
|---|---|
| 범위 | 기존 WebFlux module 확장과 published consumer 검증만 포함하고 producer source는 변경하지 않는다 |
| dependency | Exposed `1.6.1` 및 Bluetape Exposed `2.2.0-SNAPSHOT` alias와 두 enforced BOM의 selected graph를 별도 게이트로 둔다 |
| RED 경계 | no-default routing, registry exact lookup, lifecycle destroy hook, PostgreSQL contract 테스트를 production wiring 전에 추가한다 |
| lifecycle | `Mono<Void>`를 fire-and-forget로 버리지 않고 `closeSuspending()`을 await하는 `DisposableBean` 계약을 계획에 고정했다 |
| database | H2와 `-PuseDB=POSTGRESQL`을 같은 JVM에서 섞지 않고, Docker/Colima 환경 실패를 기능 실패와 분리한다 |
| 문서 | `2.2.0-SNAPSHOT`/Exposed 좌표, Context → pool registry → `R2dbcDatabase` → transaction 흐름, borrowed/owned ownership과 no-global fallback을 한영 README에 반영한다 |
| 복구 | catalog → lifecycle/config → executor/routing → tests/docs 순서의 rollback을 명시한다 |

## 기준선과 RED 증거

- 기준선: `./gradlew :04-connection-factory-per-tenant-spring-webflux:test -PuseDB=H2`
  — 37개 통과.
- 의도된 RED: 신규 테스트 컴파일 시 `TenantR2dbcResourceRegistry`와
  `io.bluetape4k.exposed.tenant`가 아직 target module dependency에 없어
  `Unresolved reference`로 실패한다. 로그는 ignored
  `docs/testlogs/2026-12-17-issue-249-r2dbc-red.log`에 보존했다.
- 기존 production source는 변경하지 않았고, 현재 변경은 version alias와 test
  contract에 한정한다.

## 다음 게이트

published POM/JAR preflight를 다시 확인한 뒤 target module에 enforced BOM과
tenant adapter를 연결한다. 그 후에만 lifecycle/config production wiring과
H2/PostgreSQL GREEN 전환을 시작한다.
