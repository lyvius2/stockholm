# protocol — 데몬·셸·relay가 주고받는 메시지의 단일 정의

JSON Schema(draft 2020-12)가 원본이고, 타입은 `generate.sh`가 quicktype으로 만든다. 생성물은 커밋하지 않는다(`backend/build/generated/protocol/kotlin`, `desktop/src/renderer/generated`).

- **TypeScript**는 모든 스키마에서 만들고 렌더러는 이것만 쓴다(손으로 중복 정의하지 않는다).
- **Kotlin**은 `common`·`events`(데몬이 payload로 직렬화하는 것)만 만들고 폴더별 하위 패키지(`banghak.stock.shared.protocol.common` …)에 둔다. `api` 응답은 컨트롤러 DTO(Kotlin)가 원본이고 스키마는 그것을 옮겨 적은 것이라, 스키마를 바꾸면 DTO도 같이 고친다(테스트 `AuthApiTest`·`SetupApiTest`가 응답 형태를 검사함).

## 규약

- 금액·수량·환율은 **문자열**(decimal). 화면은 표시만 하고 계산은 데몬이 한다.
- 시각은 ISO-8601 UTC 문자열(`2026-09-26T00:00:00Z`).
- enum 값은 Kotlin enum 이름과 같은 대문자 스네이크(`COMMAND`, `AUTO_BUY`).
- 비밀값(키·토큰·계좌번호)은 어떤 스키마에도 두지 않는다. 봉투의 `body`는 항상 객체이며, relay를 지나는 `SYNC`는 `{ "ciphertext": "<base64>" }` 한 필드만 갖는다(코드 생성기가 무형 값을 받지 못해 객체로 고정, 2026-09-26).

## 폴더

| 폴더 | 내용 |
|---|---|
| `schemas/common/` | 봉투(`envelope`)와 공용 값 정의 `_values`(밑줄 시작 = `$defs` 만 있어 타입을 만들지 않고 `$ref` 로만 씀) |
| `schemas/events/` | 이벤트 로그 payload(동기화 대상) |
| `schemas/api/` | 로컬 REST 요청·응답. 응답은 컨트롤러 DTO 가 원본이고 `engine/adapter/in/web` 의 `*ApiTest` 가 스키마 적합성을 검사함. 경로 대응은 아래 표 |
| `schemas/stream/` | 로컬 WebSocket(`/ws`) 메시지. 화면 → `stream-client-message`(subscribe: 보는 종목 전체 선언), 데몬 → `stream-server-message`(quote·orderBook·liveCandle·feedState, 배열로 묶어 보냄). Kotlin 은 어댑터 DTO(`engine/adapter/in/ws/StreamMessages.kt`)가 원본이고 테스트 `LocalStreamHandlerTest` 가 스키마 적합성을 검사함 |
| `schemas/relay/` | relay 경유 메시지(7단계) |

## 로컬 REST 경로와 스키마

모든 경로는 로컬 토큰 + 세션이 필요하고(`/setup/*`·`/session/login`·`/session/users`·`/session/register`·헬스·`/assets/consent/callback` 제외), 오류 본문은 `api-error`.

| 경로 | 요청 | 응답 |
|---|---|---|
| `GET /setup/state` 등 마법사 | — | `api-setup-state`·`api-credential-check`·`api-totp-enrollment` |
| `GET /admin/credential-kinds` | — | `api-credential-kind`(배열) |
| `POST /session/login`, `GET /session/users`, `GET /me` | — | `api-login`·`api-user` |
| `GET /me` · `PUT /me/profile` | — · `api-profile-update` | `api-profile`(본인만, 개인정보 포함) |
| `GET /me/notifications` · `PUT /me/notifications` | — · `api-notification-preferences` | `api-notification-preferences` |
| `GET /session/start-stock` | — | `api-start-stock` |
| `PUT /session/last-viewed-stock` | `api-last-viewed-stock` | — |
| `GET /session/chart-view` · `PUT /session/chart-view` | — · `api-chart-view` | `api-chart-view` |
| `GET /session/panel-view` · `PUT /session/panel-view` | — · `api-panel-view` | `api-panel-view` |
| `GET /session/layout-view` · `PUT /session/layout-view` | — · `api-layout-view` | `api-layout-view` |
| `GET /history/realized?from&to&unit&market`(from·to 는 YYYY-MM-DD, 국내 KST·미국 ET 로 해석) | — | `api-realized-history` |
| `GET /history/orders?from&to&market` | — | `api-order-listing`(배열, 열린 주문 전부 + 기간 안 닫힌 주문) |
| `GET /history/trades?from&to&unit&market` | — | `api-trade-history` |
| `GET /history/capital-gains?year` | — | `api-capital-gains` |
| `GET /market/chart?market&code&resolution&before&count` | — | `api-chart` |
| `GET /market/movers?market` | — | `api-mover-board` |
| `GET /market/quote?market&code` · `GET /market/order-book?market&code` | — | `api-quote` · `api-order-book`(스트림 끊김 시 폴링) |
| `GET /market/sessions` | — | `api-market-sessions` |
| `GET /market/index-ticker` | — | `api-index-ticker`(스트림 `indexTicker` 와 같은 모양) |
| `GET /portfolio/valuation` | — | `api-portfolio-valuation` |
| `GET /orders/ticket?market&code` | — | `api-order-ticket` |
| `GET /orders/ticket/buyable?market&code&price` | — | `api-buyable-quantity` |
| `GET /notifications?limit` | — | `api-notifications` |
| `POST /notifications/read` | `api-notifications-read` | `api-notifications` |
| `GET /trading-trend?market&code` | — | `api-trading-trend` |
| `GET /short-interest?market&code` | — | `api-short-interest` |
| `POST /orders` | `api-order-request` | `api-order-placement` |
| `GET /orders/open` · `GET /orders/today` | — | `api-order-listing`(배열) |
| `POST /orders/{brokerOrderId}/amend` | `api-order-amendment` | `api-order-placement` |
| `POST /orders/{brokerOrderId}/cancel` | — | `api-cancel-placement` |
| `GET /conditional-orders?scope&market&code&cursor` | — | `api-conditional-orders` |
| `POST /conditional-orders`, `POST /conditional-orders/{id}/amend` | `api-conditional-order-request` | `api-conditional-order-placement` |
| `POST /conditional-orders/{id}/cancel` | — | `api-conditional-cancel` |
| `GET /stocks?query&limit` · `GET /stocks/{market}/{code}` | — | `api-stock-summary`(배열 · 단건, 없으면 404) |
| `GET /watchlist` | — | `api-watchlist` |
| `POST /watchlist/groups` · `PUT /watchlist/groups/{groupId}` · `DELETE /watchlist/groups/{groupId}` | `api-watchlist-group-request` · 같음 · — | `api-watchlist-group` · — · — |
| `POST /watchlist/items` · `DELETE /watchlist/groups/{groupId}/items/{market}/{code}` | `api-watchlist-item-request` · — | `api-watchlist-item` · — |
| `PUT /watchlist/groups/{groupId}/order` | `api-watchlist-order-request` | — |
| `GET /knowledge/recent?market&code&types&limit` · `GET /knowledge/search?q&types&limit` | — | `api-knowledge-hits` |
| `GET /market/day-summary?market&code` | — | `api-day-summary` |
| `GET /stocks/{market}/{code}/flags` | — | `api-stock-flags` |
| `GET /disclosures?market&code&limit` | — | `api-disclosures` |
| `GET /news?market&code&limit` | — | `api-symbol-news` |
| `GET /pension/quarterly` · `GET /pension/annual` | — | `api-pension-quarterly`(없으면 404) |
| `GET /fundamentals/financials?market&code` | — | `api-financials`(없으면 404) |
| `GET /fundamentals/dividends?market&code` | — | `api-dividends`(없으면 404) |
| `GET /fundamentals/industry?market&code` | — | `api-industry`(없으면 404) |
| `GET /assets` | — | `api-asset-snapshot` |
| `GET /assets/consent` · `DELETE /assets/consent` | — | `api-asset-consent` · — |
| `POST /assets/consent` | — | `api-asset-consent-start` |
| `GET /assets/consent/callback?code&state` | 브라우저(세션 없음, state 로 확인) | HTML |

오류 상태: 잘못된 값 400 · 세션 401 · 가드레일 위반 422(`violations`) · 확인 필요 428(`notes`) · 증권사 거부 422(`tickSize`·`nearestPrices`) · 증권사·시세 못 받음 503.

## 생성

```bash
./protocol/generate.sh          # Kotlin + TypeScript 동시 생성
```

## Changes

| 날짜 | 변경 |
|---|---|
| 2026-09-27 | `schemas/api/*` 7개 추가(setup-state·credential-kind·credential-check·user·login·totp-enrollment·error). Kotlin 생성 범위를 common·events로 한정, TS 이름은 `--acronym-style original` |
| 2026-10-01 | `schemas/stream/` 추가(로컬 WebSocket 메시지) |
| 2026-10-05 | TS 생성에 `--no-date-times`: `instant` 가 `Date` 가 아닌 `string` 으로 나옴(JSON 런타임과 일치) |
| 2026-10-06 | `api-asset-snapshot`·`api-asset-consent`·`api-asset-consent-start` 추가(F16), 콜백 경로 표 |
| 2026-10-06 | `api-stock-summary` 추가(종목 조회·검색) |
| 2026-10-06 | `api-quote`·`api-order-book` 추가(스트림 끊김 시 폴링) |
| 2026-10-07 | `api-order-listing` 추가(미체결·오늘 체결 탭) |
| 2026-10-07 | `api-order-listing`: `canChange` → `canAmend`(지정가만)·`canCancel`, `closedAt` 추가(오늘 분류 기준) |
| 2026-10-13 | `api-chart-view` 추가(자세한 차트 토글·모드별 기간 탭, 사용자 설정) |
| 2026-10-13 | 관심종목 스키마 6개 추가(`api-watchlist`·그룹·종목·요청 셋) |
| 2026-10-13 | `api-order-listing` 에 `fee`·`tax` 추가. `api-realized-history`·`api-trade-history`·`api-capital-gains`·`api-panel-view` 추가(F18·F20 패널) |
| 2026-10-13 | `api-profile`(본인 프로필, 개인정보 포함) 추가 — `api-user` 는 로그인 전에도 보이므로 개인정보 없음. `api-profile-update`·`api-notification-preferences` 추가(F21) |
| 2026-10-05 | `schemas/api/` 15개 추가(차트·급등락·지수·평가·시작 종목·주문·조건주문), `api-error` 에 주문 경로 상세 필드. 로컬 REST 경로 표 |
| 2026-10-13 | `api-asset-snapshot` 에 `totals`(요약 3칸 + 부채 + 미조회 건수, 데몬 합산) 추가 |
| 2026-10-17 | `api-layout-view` 추가(네 영역 구분선 비율·서랍 폭, 사용자 설정) |
| 2026-12-02 | `api-knowledge-hits` 추가(종목의 최근 공시·뉴스 조회, 지식 검색) |
| 2026-12-02 | `api-disclosures` 추가(종목의 공시 목록: 분류·접수일·감지 시각·정정 연결·원문 주소) |
| 2026-12-03 | `api-day-summary`·`api-stock-flags` 추가, 현재가(`api-quote`·스트림 quote)에 등락 `change` 추가(공용 값 `priceChange`) |
| 2026-12-03 | `api-symbol-news` 추가(종목 서랍의 뉴스 목록) |
| 2026-12-03 | `api-pension-quarterly` 추가(국민연금 13F 최근 분기 보유와 전분기 대비) |
| 2026-12-03 | `api-financials` 추가(종목의 최근 3개년 주요 재무 항목과 비율) |
| 2026-12-03 | `api-disclosures`: 미국 SEC 서류도 실음. `firstSeenAt`을 null 허용으로, `acceptedAt` 추가 |
| 2026-12-03 | `api-dividends` 추가(배당기준일 기준의 배당 이력·주기·수익률) |
| 2026-12-04 | `api-market-sessions`: 장중 차트가 가로축으로 잡는 거래일 구간 `dayOpensAt`·`dayClosesAt` 추가(null 허용) |
| 2026-12-04 | `api-industry` 추가(산업군 안 시가총액 순위·20거래일 수익률·관련 종목) |
| 2026-12-04 | `api-dividends`: 미국 종목도 실음. `exDate` 추가, `url`을 null 허용으로, `kind`에 월·반기·연·특별 추가, `perShare`는 통화 자릿수로 반올림하지 않은 값. `api-financials`는 미국 종목(달러)도 실음 |
| 2026-12-04 | `api-buyable-quantity` 추가(`GET /orders/ticket/buyable`): 입력한 지정가로 살 수 있는 최대 정수 주수 |
| 2026-12-05 | 알림 센터: `api-notifications`·`api-notifications-read`, 공용 정의 `common/_notification`, `stream-server-message`에 `notification`(그 사용자의 연결에만). `api-notification-preferences`의 종류에 `DISCLOSURE` |
| 2026-12-05 | 수급 요약: `api-trading-trend`(국내 종목만, 수량·비율은 문자열, 항목마다 기준일) |
| 2026-12-06 | 미국 공매도 잔고: `api-short-interest`(미국 종목만, 수량·비율은 문자열) |
| 2026-12-07 | `GET /admin/credential-kinds` 추가: 마법사가 끝나면 `/setup/catalog`가 404라 공유 키 화면이 키 종류를 받지 못했음 |
