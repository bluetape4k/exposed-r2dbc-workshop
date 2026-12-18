# #251 R2DBC DAO ID 전략 consumer 구현 계획

## 순서

1. `Exposed161R2dbcDaoConsumerTest.kt`에 production `R2dbcDaoIdEntityContractTest`
   패턴을 적용해 wrapper별 Table/Entity와 H2 contract를 추가한다. 먼저
   published fixture compile에서 import/API 경계를 확인한다.
2. 기존 PostgreSQL sequential test를 확장해 wrapper 생성·조회·관계·삭제를
   같은 transaction에서 확인하고, 정렬은 R2DBC select Flow를 transaction
   안에서 수집한다.
3. fixture README 두 언어와 custom-entities module README 두 언어에 DAO
   consumer 실행법, H2/PostgreSQL 조건, UUID ABI, JDBC counterpart 링크를
   반영한다. root DSL의 기존 설명은 유지한다.
4. fixture targeted test → `assertPublishedGraph`/strict provenance → root
   module targeted test 순으로 실행하고 `git diff --check` 및 최종 diff를
   검토한다. Testcontainers/PostgreSQL은 다른 저장소 검사와 병렬 실행하지
   않는다.

## 롤백과 증거

published metadata와 version catalog는 dependency set이 바뀌지 않으므로
수정하지 않는다. snapshot resolution 또는 PostgreSQL contract가 실패하면
해당 증거를 보존하고 H2 결과를 과장하지 않은 채 구현 단계로 되돌린다.

## 완료 조건

H2와 가능한 PostgreSQL contract, strict graph/provenance, 양언어 README parity가
fresh 결과로 확인되고, branch가 한국어 Lore commit과 PR 생성이 가능한 상태가
된다. 병합과 canonical sync는 별도 승인 후 수행한다.
