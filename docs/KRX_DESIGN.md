# KRX Open API 어댑터 규격 — 국내 일별 시세·종목 기본정보·지수·ETF

> 문서 지도: [docs/INDEX.md](INDEX.md) · 기준 문서: [PROJECT.md](../PROJECT.md) · 작업 규칙: [CLAUDE.md](../CLAUDE.md) · 개발 순서: [DEVELOPMENT_PLAN.md](DEVELOPMENT_PLAN.md)

작성: 2026-09-25 / 상태: **[확인함]** — 8개 API의 엔드포인트·요청·응답 필드는 KRX가 배포한 개발 명세서(docx, `docs/external/krx/`, 저장소 밖)로 확인. 전송 방식·값 형식·종목코드 형식·휴장일 응답은 학습 테스트(`KrxLearningTest`)로 확인함. 전일 자료가 열리는 시각·호출 한도는 [확인 필요] / 관련: [`docs/EXTERNAL_APIS.md`](EXTERNAL_APIS.md) 2.3, [`docs/STOCK_INFO_DESIGN.md`](STOCK_INFO_DESIGN.md) 3.3·3.6, [`PROJECT.md`](../PROJECT.md) F5·F10·F15

## 1. 결론 요약

- 인증키 확보됨. 모든 API가 같은 모양이다: `POST https://data-dbg.krx.co.kr/svc/apis/{그룹}/{서비스}`, 요청 본문 `{"basDd":"YYYYMMDD"}`, 헤더 `AUTH_KEY: {키}`, 응답 `{"OutBlock_1":[…]}`. 값은 **전부 문자열**이고 없는 값은 `"-"`.
- **일별(전일 확정치)** 데이터, 2010-01-04부터. 장중 값은 없다. 한 호출이 그날의 **전 종목**(또는 전 지수)을 돌려주므로 하루 몇 번 호출로 끝난다.
- 우리 용도: 전 종목 일별 OHLCV·시총·상장주식수(F5 스크리닝, F10 백테스트), 종목 마스터 검증(상장일·액면가·주식종류·영문명), ETF의 NAV·순자산·기초지수(F15 ETF 탭 헤더·괴리율), KOSPI·KOSDAQ·KRX 지수 시리즈(F15 산업군의 업종 지수, F9 리포트).
- **주의: 종목기본정보에 업종(산업 분류) 필드가 없다.** 소속부·증권구분·주식종류뿐이다. F15 산업군 탭의 KRX 업종은 이 API로 못 채운다(6장).
- 키는 공유 키(admin, Keychain). API마다 이용 신청(기간제)이 필요하므로 만료 전 재신청 알림을 둔다.

## 2. 공통 규칙

| 항목 | 값 | 상태 |
|---|---|---|
| 호스트 | `https://data-dbg.krx.co.kr` | 확인함 |
| 인증 | 요청 헤더 `AUTH_KEY: {인증키}` | 확인함(서비스 페이지 안내) |
| 요청 | `InBlock_1` = `{"basDd":"YYYYMMDD"}` 하나. JSON 본문 POST와 GET 쿼리(`?basDd=`) 둘 다 같은 응답(HTTP 200, 같은 행 수)을 줌. 구현은 JSON 본문 POST | 확인함(학습 테스트) |
| 응답 | `{"OutBlock_1":[{…}]}`. 모든 값 `string`. **결측은 빈 문자열 `""`**(명세서의 `"-"`가 아님. 예: 지수 `코스피 (외국주포함)` 행의 종가·등락률, 유가증권 소속부). 숫자에 천 단위 쉼표 없음, 음수는 `-10`·`-0.23`처럼 부호만 붙음 → 파서는 빈 문자열과 `"-"`를 값 없음으로 보고 나머지는 그대로 `BigDecimal` | 확인함(학습 테스트) |
| 기준일 | `basDd`는 영업일. 휴장일(20250101)을 넣으면 HTTP 200에 빈 배열(확인함). 전일 데이터가 열리는 시각 [확인 필요: 예상 다음 영업일 새벽~오전. 일요일 22:33 조회에서 직전 금요일 자료까지 열려 있었음] | |
| 한도 | 문서에 없고 응답 헤더에도 한도 관련 값이 없음 [확인 필요]. 1초 간격 약 30회 호출에서 거절 없음. 하루 십수 회 호출이라 위험 낮음. 어댑터는 초당 1회 + 429·5xx 지수 백오프 | |
| 이용 신청 | API별 1·3·6·12개월. 만료 30일 전 admin 알림(설정에 만료일 기록) | 확인함 |

## 3. 엔드포인트와 필드 [확인함]

### 3.1 주식 일별매매정보 — `sto/stk_bydd_trd`(유가증권), `sto/ksq_bydd_trd`(코스닥)

`BAS_DD` 기준일자 · `ISU_CD` 종목코드 · `ISU_NM` 종목명 · `MKT_NM` 시장구분 · `SECT_TP_NM` 소속부 · `TDD_CLSPRC` 종가 · `CMPPREVDD_PRC` 대비 · `FLUC_RT` 등락률 · `TDD_OPNPRC` 시가 · `TDD_HGPRC` 고가 · `TDD_LWPRC` 저가 · `ACC_TRDVOL` 거래량 · `ACC_TRDVAL` 거래대금 · `MKTCAP` 시가총액 · `LIST_SHRS` 상장주식수

→ `Candle`(일봉, `Symbol(KR, ISU_CD)`) + `DailyMarketStat(시총·상장주식수·거래대금)`. 일별매매정보의 `ISU_CD`는 **6자리 단축코드**(961행 전부 6자리, 예 `095570`)이고, 종목기본정보의 `ISU_CD`는 표준코드(`KR7095570008`)·`ISU_SRT_CD`가 단축코드임(확인함). 같은 이름의 필드가 서비스마다 뜻이 다르므로 파서를 서비스별로 나눌 것.

### 3.2 종목기본정보 — `sto/stk_isu_base_info`, `sto/ksq_isu_base_info`

`ISU_CD` 표준코드(ISIN, `KR7…`) · `ISU_SRT_CD` 단축코드(6자리) · `ISU_NM` 한글 종목명 · `ISU_ABBRV` 한글 종목약명 · `ISU_ENG_NM` 영문 종목명 · `LIST_DD` 상장일 · `MKT_TP_NM` 시장구분 · `SECUGRP_NM` 증권구분(주권·ETF·ETN·리츠 등) · `SECT_TP_NM` 소속부 · `KIND_STKCERT_TP_NM` 주식종류(보통주·우선주) · `PARVAL` 액면가 · `LIST_SHRS` 상장주식수

→ 종목 마스터 검증·보완: 상장일(F7 "신규 상장 직후" 제외 필터의 근거), 우선주 여부, ISIN, 영문명, 증권구분(ETF·ETN 판별 → F15 구성종목 탭 전환). **업종 없음.**

### 3.3 ETF 일별매매정보 — `etp/etf_bydd_trd`

`BAS_DD` · `ISU_CD` · `ISU_NM` · `TDD_CLSPRC` 종가 · `CMPPREVDD_PRC` · `FLUC_RT` · `NAV` 순자산가치 · `TDD_OPNPRC` · `TDD_HGPRC` · `TDD_LWPRC` · `ACC_TRDVOL` · `ACC_TRDVAL` · `MKTCAP` · `INVSTASST_NETASST_TOTAMT` 순자산총액 · `LIST_SHRS` 상장좌수 · `IDX_IND_NM` 기초지수명 · `OBJ_STKPRC_IDX` 기초지수 종가 · `CMPPREVDD_IDX` 기초지수 대비 · `FLUC_RT_IDX` 기초지수 등락률

→ F15 ETF 탭 헤더의 추적지수·순자산, **괴리율 = (종가 − NAV) ÷ NAV**, 기초지수 등락률과 ETF 등락률 차이(추적 오차 참고). 구성종목·운용사·총보수는 **없다**(3.6 출처 별도).

### 3.4 지수 일별시세정보 — `idx/kospi_dd_trd`, `idx/kosdaq_dd_trd`, `idx/krx_dd_trd`

`BAS_DD` · `IDX_CLSS` 계열구분 · `IDX_NM` 지수명 · `CLSPRC_IDX` 종가 · `CMPPREVDD_IDX` 대비 · `FLUC_RT` 등락률 · `OPNPRC_IDX` 시가 · `HGPRC_IDX` 고가 · `LWPRC_IDX` 저가 · `ACC_TRDVOL` · `ACC_TRDVAL` · `MKTCAP` 상장시가총액

→ 시장 지수(코스피·코스닥·KRX 300 등)와 **업종 지수**(코스피 전기·전자, 코스닥 반도체 등 — `IDX_CLSS`로 계열 구분)를 한 호출에 받는다. F15 산업군 "업종 지수 대비 20일 수익률", F9 리포트의 업종 흐름. 종목이 어느 업종 지수에 속하는지는 이 API가 말해 주지 않는다(6장).

## 4. 수집 배치

| 배치 | 호출 | 시점 | 저장 |
|---|---|---|---|
| 일별 시세 | 유가증권 1 + 코스닥 1 | 매 영업일 07:00 KST(전일분, 열리는 시각 확인 후 조정) 실패 시 1시간 간격 재시도 | `krx_daily_price(symbol, bas_dd, open, high, low, close, volume, value, mktcap, list_shrs)` |
| ETF 일별 | 1 | 같은 시각 | `krx_etf_daily(symbol, bas_dd, close, nav, net_assets, index_name, index_close, index_chg_rate)` |
| 지수 | KOSPI 1 + KOSDAQ 1 + KRX 1 | 같은 시각 | `krx_index_daily(idx_class, idx_name, bas_dd, open, high, low, close, volume, value, mktcap)` |
| 종목기본정보 | 유가증권 1 + 코스닥 1 | 주 1회(일요일) + 신규 상장 감지 시 | `krx_issue(isin, short_code, name, abbrev, eng_name, list_dd, market, secu_group, sect, stock_kind, par_value, list_shrs, as_of)` |
| 백필 | 위 호출 × 영업일 수 | 첫 설치 시 2010-01-04부터. 약 3,900영업일 × 6 ≈ 23,000회 → 초당 1회면 6~7시간, 야간에 나눠 실행 | 동일 |

- 하루 정상 호출 6회. 한도가 낮아도 견딘다.
- 토스 일봉과 겹치는 구간(2022-11-23 이후)은 토스를 1차로 쓰고 KRX는 검증·보정용. 그 이전은 KRX만.
- 수정주가는 없다(액면분할·감자 시 과거 가격 불연속). 종목기본정보의 액면가·상장주식수 변화로 이벤트를 감지해 조정 계수를 계산한다 [제안].

## 5. 도메인 매핑

- `MarketDataPort.candles(Symbol, Duration.ofDays(1), from, to)`의 KR 구현체에 **KRX 백필 + 토스 최신** 합성 어댑터(`CompositeKrCandleAdapter`)를 둔다. 경계일 중복은 토스 값 우선.
- 새 포트 없이 `MarketDataPort`(시세·지수)와 `FundamentalsPort.industry`(지수 대비 수익률)로 흡수. ETF 필드는 `EtfCompositionPort`가 아니라 `MarketDataPort.etfDaily(Symbol)` [제안]로 두어 구성종목 출처와 분리한다.
- 값 객체: 가격 `Money(KRW)`, 수량·상장주식수 `Quantity`, 등락률 `Percent`(문자열 "1.23" → 0.0123), 시총·거래대금 `Money`.

## 6. 설계에 주는 영향 — 업종 정보의 출처

종목기본정보에 업종 필드가 없으므로 F15 산업군 탭의 "KRX 업종"은 다른 출처가 필요하다. 후보 순서:
1. **토스 종목 정보**에 업종·GICS가 있으면 그것 [확인 필요: 2단계 학습 테스트].
2. **DART 기업개황**(`company` API)의 `induty_code`(업종 코드, 한국표준산업분류) — 키가 있고 종목당 1회면 된다. 표준산업분류 → 우리 업종 분류 표는 `core`에 둔다 [제안].
3. 지수 구성종목은 KRX Open API에 없으므로 "업종 지수 대비 수익률"은 종목의 업종을 1·2로 정한 뒤 이름이 대응하는 업종 지수(`IDX_NM`)를 고른다. 대응 표는 어댑터 안.

이 결정은 [`docs/STOCK_INFO_DESIGN.md`](STOCK_INFO_DESIGN.md) 3.3에 반영한다.

## 7. 오류와 fail-safe

| 상황 | 동작 |
|---|---|
| 401/403 | 키·이용 신청 문제 → admin 알림, 배치 중단 |
| 빈 배열 | 휴장일 또는 미반영 → 다음 시각 재시도(하루 3회까지), 이후 "미수집" 표시 |
| 값 `"-"` | `Optional.empty`. 스크리닝에서 결측 종목은 제외 |
| 필드 누락·이름 변경 | 학습 테스트 실패로 감지. 저장하지 않고 admin 알림 |
| 호출 초과(429) | `Retry-After` 없으면 10분 대기 |

주문 경로와 무관하다. 시세 백필이 늦어도 자동 매매는 토스 시세로 돈다.

## 8. 테스트

- 학습 테스트(WireMock): 8개 응답 샘플(명세서 sample 형식 + 실제 1일치), 빈 문자열 결측, 음수 부호, 휴장일 빈 배열, 401. 실제 응답 5행씩의 픽스처는 `backend/src/test/resources/wiremock/krx/`.
- 파서: 문자열 → `BigDecimal`/`Percent` 변환, 등락률 부호, 상장주식수 정수.
- 합성 캔들 어댑터: 경계일(2022-11-23) 앞뒤에서 토스 우선 규칙, 빠진 날 없음.
- 배치: 고정 `Clock`으로 07:00 KST 실행, 재시도 3회, 백필 야간 창.

## 9. 열린 항목

1. ~~요청 전송 방식, 값의 쉼표 여부, `ISU_CD` 형식~~ 학습 테스트로 확인함(2장·3장에 반영).
2. 전일 데이터가 열리는 시각과 호출 한도. 평일 아침에 학습 테스트를 다시 돌려 열리는 시각을 좁힐 것.
3. 업종 출처 결정(6장): 토스 종목 정보 → DART 기업개황 순으로 확인.
4. ETF 구성종목 국내 출처(별도 결정, [`docs/STOCK_INFO_DESIGN.md`](STOCK_INFO_DESIGN.md) 3.6).
5. 이용 신청 만료 관리(설정 항목·알림).
6. **관리종목 표현(학습 테스트 결과)**: 코스닥은 종목기본정보·일별매매정보의 소속부(`SECT_TP_NM`)가 `관리종목(소속부없음)`(144종목)·`투자주의환기종목(소속부없음)`(35종목)으로 옴. 그 밖의 값은 `우량기업부`·`중견기업부`·`벤처기업부`·`기술성장기업부`·`외국기업(소속부없음)`·`SPAC(소속부없음)`. **유가증권은 소속부가 전 종목 빈 문자열이라 이 API로는 관리종목을 알 수 없음** → 유가증권 관리종목 출처는 결정 필요.

## 10. 구현 현황 — 일별 수집

- **구성**: `KrxDailyCollector`(`engine/application/market`) → `KrxDailyAdapter`(서킷 `krx`, 호출 사이 1초 간격 `stockholm.krx.min-interval`) → `JooqKrxDailyStore`(`krx_daily_price`·`krx_etf_daily`·`krx_index_daily` 일괄 upsert).
- **무엇을 언제**: 한 시간마다 확인해, 어제까지의 최근 열흘 중 평일이면서 주식 시세가 없는 날을 오래된 날부터 받는다. 하루치는 호출 6회(주식 2 + 지수 3 + ETF 1). 여섯 응답이 모두 차 있을 때만 저장하며(한쪽 시장이나 ETF·지수가 비어 있으면 그날은 받지 않은 날로 남김), 주식 시세를 마지막에 저장하므로 도중에 실패한 날도 다음에 처음부터 다시 받는다. 한 날을 받지 못해도 그 뒤의 날은 계속 받는다. 다만 여섯 서비스 중 하나라도 이용 신청이 빠져 있으면 어느 날도 저장되지 않는다.
- **빈 응답**: 거래소는 휴장일과 아직 자료를 열지 않은 날에 똑같이 빈 응답을 준다. 그래서 비어 있던 날은 여섯 시간 뒤에 다시 묻는다(4장의 "07:00 KST" 대신, 열리는 시각을 모르는 동안의 방식). 장 달력으로 휴장일을 건너뛰는 것은 아직 하지 않았다(휴장일 하루에 여섯 시간마다 호출 2회).
- **값**: 숫자는 문자열 그대로 `BigDecimal`로 읽고(ETF 순자산가치의 소수 보존) 빈 문자열과 `-`는 없는 값으로 둔다. 종목코드나 지수 이름이 빈 줄은 버린다.
- **실제 하루치로 확인(2025-01-02)**: 주식 2,745 · ETF 935 · 지수 134(종가가 빈 지수 2).
- **아직 없는 것**: 2010년부터의 과거 적재(약 23,000회, 실행 시간대 결정 필요), 종목기본정보 주 1회 적재(`krx_issue` 표가 아직 없음), 토스 일봉과의 합성(5장), 수정주가 계수.

## Changes

| 날짜 | 변경 |
|---|---|
| 2026-11-29 | 학습 테스트 결과 반영: 전송 방식(POST·GET 모두 가능), 결측은 빈 문자열, 쉼표 없음, 일별매매 `ISU_CD`는 6자리, 휴장일은 빈 배열, 코스닥 소속부의 관리종목 표현. 유가증권은 소속부가 비어 관리종목 출처 없음 |
| 2026-12-02 | 10장 구현 현황 추가(일별 수집: 최근 열흘의 빠진 평일, 빈 날 재시도, 실제 하루치 확인) |
| 2026-12-03 | 과거 적재 구현: 데몬을 `--stockholm.krx.backfill-from=YYYY-MM-DD`로 띄우면 그날부터 받지 않은 평일을 오래된 날부터 받음(다시 주면 이어 감). 2010-01-04부터 실행, 2010년 자료도 여섯 응답이 모두 참 |
