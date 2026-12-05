# Issue #245 R2DBC consumer baseline

- 측정 시각: 2026-12-05 (Asia/Seoul)
- branch: `feat/issue-245-exposed-161-r2dbc-consumer`
- HEAD: `fba92c69b363573c2be2914b0e2a248a1e94899d`
- 명령: `./gradlew test --no-daemon --no-configuration-cache`
- 결과: `BUILD SUCCESSFUL in 9m 11s`
- test XML 합계: 2,796건
- skipped 합계: 294건
- failure/error: non-zero `failures`/`errors` attribute 없음
- 로그 보관: `/tmp/exposed-workshop-r2dbc-baseline.log` (작업 세션 로컬 보조 로그)

이 baseline은 producer fixture와 catalog/module 변경 전 `develop` 기반 시작 상태를 고정한다. skipped는 성공으로 재분류하지 않고 이후 positive/negative fixture와 backend evidence에서 별도 집계한다.
