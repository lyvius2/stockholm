# 종목 정보 서랍 (F15) — 재무제표 · 배당 · 산업군 · 관련 종목 · 공시

> 문서 지도: [docs/INDEX.md](INDEX.md) · 기준 문서: [PROJECT.md](../PROJECT.md) · 작업 규칙: [CLAUDE.md](../CLAUDE.md) · 개발 순서: [DEVELOPMENT_PLAN.md](DEVELOPMENT_PLAN.md)

작성: 2026-09-24 / 상태: **[확정 2026-09-25]** — 탭·항목·마지막 탭 기억 승인. ETF 구성종목 탭은 화면·설계 유지, **구현 보류**(국내 데이터 제공자 확보 시 해제). 배당은 정보 표시만(F7 필터에 쓰지 않음) / 관련: [`PROJECT.md`](../PROJECT.md) 9장 F15·11.3, [`docs/EXTERNAL_APIS.md`](EXTERNAL_APIS.md) 1.3(DART)·2.6(EDGAR), [`docs/RAG_DESIGN.md`](RAG_DESIGN.md) 4.3·5장, [`docs/DEBATE_DESIGN.md`](DEBATE_DESIGN.md) 3.1(동종 종목), 화면 설계 아티팩트 v22 "종목 정보 서랍"

## 1. 결론 요약

- 2번 영역(가격) 헤더의 **ⓘ 정보** 버튼(⌘I)으로 여는 **오른쪽 서랍**. 순서는 **|Main|종목 정보|급등락|** 이고 오른쪽 둘은 겹쳐 열린다. **좌우는 배타**: 오른쪽이 열리면 커뮤니티·관심종목이 슬라이딩하며 자동으로 닫히고, 왼쪽이 열리면 오른쪽 둘이 닫힌다 [확정 2026-09-24].
- 탭 다섯: **재무제표**(기본) · **배당** · 산업군 · 관련 종목 · 공시. 재무제표와 배당이 중심이다. **ETF는 재무제표 대신 구성종목 탭이 기본**이다(3.6, [확정 구성 2026-09-25]).
- 국내는 **DART**가 원천(재무제표·배당·공시), 토스 API가 업종·시세를 보탠다. 미국은 SEC EDGAR. 모두 구조화 데이터라 LLM을 거치지 않는다(산업군 요약만 RAG 요약).
- 숫자는 데몬이 `BigDecimal`로 계산해 문자열로 내려주고 프론트는 표시만 한다. 정정 공시는 값을 덮지 않고 버전으로 쌓는다. 배당·재무는 정보이지 어떤 자동 주문의 조건도 아니다.

## 2. 서랍 규칙

| 항목 | 값 |
|---|---|
| 여는 곳 | 2번 영역 헤더 "ⓘ 정보" 버튼, ⌘I. 상단 바에는 두지 않는다(종목 단위 정보라 종목이 보이는 자리에 둠) |
| 닫는 법 | ✕ · 같은 버튼 · Esc |
| 폭 | 기본 32%, 구분선으로 15~50%, 더블클릭 복원, 사용자 설정 저장·동기화 |
| 겹침 | 오른쪽: \|Main\|종목 정보\|급등락\|. 둘 다 열리면 네 영역은 두 폭의 합만큼 왼쪽으로 밀린다 |
| 좌우 배타 | 오른쪽 서랍(종목 정보·급등락)이 열리면 왼쪽(커뮤니티·관심종목) 자동 닫힘, 왼쪽이 열리면 오른쪽 자동 닫힘. 급등락에서 💬를 누르면 오른쪽이 닫히고 커뮤니티가 왼쪽에 열린다 |
| 종목 변경 | 검색·관심종목·급등락·관련 종목 어디서 골라도 서랍은 열린 채 그 종목으로 갱신. 탭은 유지 |
| 저장 | 열림 상태는 저장하지 않는다(재시작 시 닫힘). 마지막 탭은 사용자 설정으로 기억 [확정 2026-09-25] |

## 3. 탭별 내용과 출처

### 3.1 재무제표 (기본)

- 요약 3칸: 매출액(전년 대비), 영업이익(이익률), ROE(부채비율).
- 표: 매출액 · 매출총이익 · 영업이익 · 영업이익률 · 당기순이익 · EPS · BPS · 부채비율 · ROE, **최근 3개년**(연간) 또는 **최근 4~8분기**(분기 토글). 연결(CFS) 기본, 별도(OFS) 토글. 단위 억원(미국은 백만 달러).
- 최근 분기 한 줄(매출·영업이익·YoY·접수일)과 원문 링크(`https://dart.fss.or.kr/dsaf001/main.do?rcpNo={rcept_no}`).
- 출처(국내): DART **단일회사 전체 재무제표**(`fnlttSinglAcntAll`, `reprt_code` 11011/11012/11013/11014, `fs_div` CFS/OFS). 표준 항목은 어댑터가 계정 ID(`account_id`, IFRS 태그)로 뽑고, 태그가 없으면 `account_nm` 표준 명칭 표로 대응한다. 비율(이익률·부채비율·ROE)은 데몬이 계산. 주요 재무지표 API(`fnlttSinglIndx`)는 검증용 보조 [확인 필요: 엔드포인트명은 구현 시 개발가이드와 대조].
- 출처(미국): EDGAR **company facts**(XBRL `us-gaap` 태그: Revenues, GrossProfit, OperatingIncomeLoss, NetIncomeLoss, EarningsPerShareDiluted, StockholdersEquity, Liabilities…). 10-K/10-Q 단위.
- 금융업(은행·보험·증권)은 항목이 다르다: 영업수익·순이자이익·BIS/RBC 등 업종별 표를 따로 둔다 [제안].

**구현(미국 재무제표)**: SEC EDGAR company facts(`/api/xbrl/companyfacts/CIK{10자리}.json`, 수 MB)를 흘려 읽어 쓰는 태그만 모은다. 연간 보고서(10-K)에는 비교용으로 앞선 해의 값도 실리고 그 줄의 회계연도 표시는 보고서의 것이라, **회계연도는 값의 기간 종료일로 가린다**(손익은 기간이 350~380일인 값, 재무상태표는 그 종료일의 시점 값, 같은 값이 여럿이면 늦게 제출된 것). 태그 후보: 매출 `Revenues` → `RevenueFromContractWithCustomerExcludingAssessedTax` → `…IncludingAssessedTax` → `SalesRevenueNet`, EPS `EarningsPerShareDiluted` → `Basic`, 자본 `StockholdersEquity` → 비지배지분 포함, 부채는 없으면 부채와 자본 총계 − 자본. 화면은 백만 달러, 연도는 회계연도가 끝난 해. 애플·JP모건·엔비디아(1월 결산)·마이크로소프트(6월 결산)로 확인했고, 은행은 매출총이익·영업이익이 없다. 20-F를 내는 외국 발행사(IFRS 태그)는 아직 뽑지 못한다.

### 3.2 배당

**구성 [확정 2026-09-24, 사용자 지정]** — 위에서 아래로:
1. **요약 3칸**: **배당 주기**(연 몇 회, 몇 월에 지급 — 최근 2년 지급월에서 추론, 예 "분기 · 4·5·8·11월") · **직전 1주당 배당액**(가장 최근 지급 회차의 주당 금액, 지급일·회차 표기) · **평균 연 배당수익률**(최근 5년, 각 연도 배당 합 ÷ 그 해 연말 종가의 평균).
2. **배당수익률 최근 1년 추이 그래프**: 주 단위 점으로, 각 시점의 값 = **최근 12개월 배당 합 ÷ 그 주 종가**(TTM 수익률). 오른쪽 끝이 현재 값. 데몬이 계산해 내려준 수열을 프론트는 그리기만 한다.
3. **배당 내역 표, 최신순**: `배당지급일 | 1주당 배당금 | 배당수익률`. 행의 수익률 = 지급일 기준 최근 12개월 배당 합 ÷ 지급일 종가.
4. **다음 배당**: 기준일 · 배당락일(D-n) · 결정 공시 예정 · 지급 예정. "기준일 전 매수 시 권리 발생, 배당락일 시가가 그만큼 낮게 시작"을 설명 문구로 둔다.

계산 정의(모두 데몬, `BigDecimal`, `RoundingMode.HALF_EVEN`, 소수 둘째 자리): 배당 주기 = 최근 24개월 지급 건수 ÷ 2를 반올림(1·2·4·12)과 지급월 집합. 수익률 분모의 종가는 토스 일봉(수정주가 아님, 액면분할이 있으면 배당금도 같은 비율로 조정 [제안]). 배당이 없는 종목은 "배당 이력 없음"만 보인다.
- 출처(국내): **현금ㆍ현물배당결정** 공시의 원문이 1차다. 구조화 API가 없어(거래소 수시공시) 회사의 거래소 공시 목록에서 보고서 이름으로 찾고 원문(HTML 표)에서 배당구분·1주당 배당금(보통주식·종류주식)·배당기준일·지급 예정일을 읽는다. 처음 여는 종목은 여섯 해치 원문(삼성전자 28건)을 읽어 `kr_dividend_decision`에 저장하고, 그 뒤에는 법인마다 하루 한 번 새 공시만 찾는다. 정기보고서 **배당에 관한 사항**(`alotMatter`)은 검증용 보조(미구현).
- **국내 종목의 날짜 기준은 배당기준일이다(사용자 결정).** 결산배당은 주주총회 승인 뒤에 지급일이 정해져 결정 공시의 지급 예정일이 비어 오고(분기배당도 회사에 따라 비어 옴), 배당기준일은 모든 공시에 있다. 따라서 위 구성에서 국내는 표가 `배당기준일 | 지급일(없으면 미정) | 1주당 배당금 | 배당수익률`이고, 주기·12개월 합·수익률·평균은 모두 배당기준일로 계산한다(주기의 달도 기준일의 달). 평균 연 배당수익률의 "해"는 배당기준일의 해이고, 결산배당 공시가 2~3월에 나오므로 3월까지는 지난해를 평균에 넣지 않는다. 종가는 KRX 일별 확정치(수정주가 아님)이며 기준일이 휴장이면 직전 거래일 종가를 쓴다.
- "다음 배당"은 배당기준일이 아직 오지 않았거나 지급을 기다리는 배당이다. 지급 예정일이 없는 배당은 배당기준일부터 넉 달 동안 기다리는 것으로 본다. 배당락일은 거래일 달력이 필요해 아직 적지 않고 "기준일 2영업일 전까지 매수" 안내만 둔다.
- 우선주는 같은 법인의 공시에서 종류주식 배당금을 쓴다(종목코드는 보통주의 끝자리만 다름). 지주회사가 함께 내는 "현금ㆍ현물배당결정(자회사의 주요경영사항)"은 그 회사 주식의 배당이 아니므로 넣지 않는다. 정정 공시는 같은 배당기준일·구분에서 접수번호가 늦은 것을 쓴다.
- 출처(미국): **Massive `/v3/reference/dividends`**(선언일·배당락일·기준일·지급일·주당 현금·주기·유형, 무료 등급 포함 — 2026-09-25 확인)가 1차. EDGAR company facts(`CommonStockDividendsPerShareDeclared`)는 검증용. 이로써 "다음 배당" 칸이 미국 종목에도 채워진다.
- **구현(미국)**: 배당 내역은 Massive `GET /stocks/v1/dividends?ticker=&sort=ex_dividend_date.desc&limit=100`에서 받아 하루 동안 메모리에만 둔다(저장 조건을 확인하지 못해 DB에 남기지 않음). 무료 등급에서도 2012년부터의 내역이 온다(학습 테스트). 금액은 뒤의 주식 분할을 반영한 `split_adjusted_cash_amount`를 쓰고 수익률의 종가는 차트의 일봉(토스, 수정주가)이라 서로 맞는다. 날짜 기준은 국내와 같이 배당기준일이며 배당락일을 함께 받아 "다음 배당"에 보인다. 구분은 주기(월·분기·반기·연)와 특별배당(`special`·`supplemental`·`irregular`)이다. 분당 5회 한도라 호출 사이를 13초 띄우고 429면 "1분 뒤 다시"로 알린다.
- 1주당 배당금은 통화 자릿수로 반올림하지 않는 전용 타입(`DividendAmount`)으로 다룬다(0.2425달러, 362.5원 같은 값이 있음).
- 배당은 정보다. F7 제외 필터·F8 매도 판단의 입력이 아니며, 넣으려면 별도 결정.

### 3.3 산업군

- KRX 업종 · GICS 분류, 업종 내 시총 순위, 업종 지수 20일 수익률과 종목의 초과 수익률. **업종의 출처**: KRX Open API 종목기본정보에는 업종 필드가 없다(2026-09-25 명세 확인). 후보 순서 — (1) 토스 종목 정보의 업종·GICS [확인 필요], (2) DART 기업개황의 표준산업분류 코드(`induty_code`) → `core`의 분류 대응 표 [제안]. **미국 종목은 Massive 종목 개요의 `sic_code`·`sic_description`**(무료 등급)으로 채운다. 업종 지수는 KRX Open API 지수 시리즈(코스피·코스닥 업종 지수, [`docs/KRX_DESIGN.md`](KRX_DESIGN.md) 3.4)에서 받고, 종목→업종 지수 대응 표는 어댑터에 둔다.
- **구현(국내)**: 산업군은 DART 기업개황의 업종 코드(`induty_code`, 한국표준산업분류)의 **중분류(앞 두 자리)** 다. 토스 종목 정보에는 업종 필드가 없어 이것이 유일한 출처다. 이름은 `core`의 `KsicDivisions` 표(10차 개정 중분류)에서 찾는다. 상장 법인 약 4천 개의 업종 코드는 데몬이 한 묶음(500개)씩 받아 `dart_corp.induty_code`에 채우며(법인마다 한 번, 처음에는 30분쯤 걸림) 그 전에는 탭이 "아직 받지 못했습니다"로 보인다.
- 탭 내용: 산업군 이름과 분류 코드, **산업군 안 시가총액 순위**(상장 종목 수 중), **최근 20거래일 수익률**(종목·산업군)과 **산업군 대비**(종목 − 산업군, %p). 값은 KRX 일별 확정치이고 수익률은 시가총액의 변화율이다(산업군은 두 날 모두 거래된 종목의 시가총액 합). KRX 업종 지수는 종목과의 대응을 알 수 없어 쓰지 않고 같은 분류의 종목으로 직접 계산한다. GICS는 출처가 없어 넣지 않았다.
- 업종 요약: DART "사업의 내용" + 업종 뉴스를 RAG로 모아 `DOCUMENT_DIGEST` 목적으로 주 1회 요약(F6 전망 요약과 같은 규칙, 출처 번호).
- "산업 동향 토론 열기" 버튼 → 4번 영역에서 산업 동향 테마 시작.

### 3.4 관련 종목

- F6 산업 동향의 **동종 종목 목록과 같은 데이터**(같은 산업 분류 시총 상위 10 + 보유·관심, 사용자 편집, 상한 14). 한 곳에서 편집하면 둘 다 바뀐다. 미국 종목의 기본 후보는 Massive 관련 종목(related companies) + SIC 동일 종목 [제안].
- **구현(국내)**: 같은 산업군의 종목을 더 가까운 분류(소분류, 코드 앞 세 자리가 같음)부터 시가총액이 큰 순서로 10개 보인다. 행은 종목명·코드·시가총액(억원)·종가·직전 거래일 대비 등락률이며 KRX 일별 확정치다(실시간 아님). 보유·관심 종목 더하기, 사용자 편집, 실시간 시세, PER, 칩은 아직 없다.
- 행: 종목명·코드·칩(보유·관심·토론 중·투자경고) · 현재가·등락률 · PER. 시세는 실시간 스트림(급등락 서랍과 같은 규칙).
- 행 클릭 → 네 영역이 그 종목으로, 서랍은 열린 채 갱신.

### 3.6 구성종목 (ETF·ETN만) [확정 구성 2026-09-25 · **구현 보류**: 국내 구성종목 데이터 제공자를 찾을 때까지. 그동안 ETF는 "구성종목 미제공" 안내 + 운용사 링크아웃]

ETF·ETN을 고르면 재무제표 탭이 숨고 이 탭이 기본으로 열린다. 위에서 아래로:
1. **구성 비율 원형 그래프**: 상위 10종목 + "기타 n종목"의 도넛, 가운데에 상위 10 합계. 범례에 종목·비율. 기준일 표기.
2. **구성종목 표**(기준일 표시): `순번 | 종목 | 자산종류 | 비율`. 자산종류는 **주식 · 채권 · 현금 · 파생(선물·스왑) · 기타(ETF·리츠·원자재)** 다섯 가지로 정규화하고, 주식은 시장(국내/미국/ADR)을 덧붙인다. 비율은 평가금액 ÷ 순자산, 합계 100%. 전체 구성은 스크롤.
3. **"어떤 ETF인가" 요약 문장**: 추적지수·운용사·총보수·순자산·환헤지 여부(구조화 값)와 함께, 어떤 산업·테마·지역으로 구성됐는지, 상위 비중·자산 구성(주식 %·현금 %)을 3~4문장으로. `DOCUMENT_DIGEST` 목적으로 **주 1회** 생성(투자설명서·운용사 상품 설명 + 구성종목의 업종 집계가 입력, 출처 번호 필수), 구성이 크게 바뀌면(상위 10 변화 20%p 이상) 즉시 재생성.

출처: 국내 ETF의 구성종목은 **KRX Open API에 없다**(2026-09-25 확인 — ETF 일별매매정보는 종가·NAV·순자산·기초지수까지). 후보는 운용사 사이트 일별 CSV(운용사별 형식) [결정 필요]. 헤더의 추적지수·순자산·괴리율은 KRX ETF 일별매매정보([`docs/KRX_DESIGN.md`](KRX_DESIGN.md) 3.3)에서 받는다. 미국 ETF는 운용사 일일 공시(예: iShares·Vanguard CSV)와 **SEC N-PORT**(월간, 공개는 분기 지연). 배당 탭은 ETF에서는 **분배금**으로 같은 구성이다. 산업군 탭은 ETF의 추적지수 업종·테마 분류를 보인다.

### 3.5 공시

- 공시 감시([`docs/EXTERNAL_APIS.md`](EXTERNAL_APIS.md) 1.3 사용 방식 1)가 모은 결과를 종목으로 걸러 최근순. **새 API 호출 없음**.
- 행: 제목(정정이면 `[정정]`), 유형 칩(재무 / 호재 / 악재 / 안내 — `core`의 공시 유형→분류 표), 접수일, **감지 시각(firstSeenAt)**, 정정 연결("정정됨 → 날짜"), 원문 링크아웃.
- 악재 유형은 가드레일 이벤트로도 흐른다는 사실을 바닥 줄에 밝힌다(표시일 뿐 여기서 판단하지 않는다).

## 4. 데이터 갱신과 캐시

| 데이터 | 갱신 시점 | 캐시 |
|---|---|---|
| 재무제표 | 공시 감시가 그 종목의 사업·분기·반기보고서(또는 정정) 접수를 감지했을 때. 그 밖에는 서랍을 처음 열 때 1회 | SQLite 표, 보고서 접수번호 단위 버전 |
| 배당 내역·주기·직전 배당액 | 배당 결정 공시 감지 시(사업보고서로 검증) | 동일 |
| 다음 배당 | 배당 결정 공시 감지 시 | 동일 |
| 평균 연 배당수익률·1년 추이 | 일 1회 장 마감 후 재계산(종가 확정 시) | 수열을 SQLite에 저장 |
| 산업군 분류·순위 | 일 1회(종목 마스터 동기화와 함께) | 동일 |
| 업종 요약 | 주 1회(관심·보유 종목은 주말 배치, 그 밖은 처음 열 때) | 1주 |
| 관련 종목 | F6과 공유 | F6 규칙 |
| 공시 목록 | 공시 감시 결과 | 공시 감시 저장소 |

DART 하루 20,000건 한도 안에서 이 서랍이 새로 쓰는 호출은 "재무제표·배당 최초 적재"와 "보고서 접수 시 재적재"뿐이다. 관심·보유 종목 30개 기준 하루 수십 건.

## 5. 도메인·포트

```java
// core.port
public interface FundamentalsPort {
  FinancialStatements statements(Symbol s, ReportPeriod period, ConsolidationBasis basis);  // 최근 N기
  DividendHistory dividends(Symbol s);                                                        // 이력 + 다음 배당(있으면)
  IndustryProfile industry(Symbol s);                                                          // 분류·순위
}
public interface EtfCompositionPort {                                                            // [제안] 3.6. KRX PDF(KR) / 운용사 CSV·N-PORT(US)
  EtfComposition composition(Symbol etf);                                                        // 기준일·구성종목·자산종류·비율·순자산·추적지수
}
public record EtfComposition(Symbol etf, LocalDate asOf, String indexName, String manager, Percent totalExpenseRatio, Money netAssets,
                             boolean currencyHedged, List<EtfHolding> holdings /* 비율 내림차순 */, Instant firstSeenAt) {}
public record EtfHolding(int rank, String name, Optional<Symbol> symbol, AssetClass assetClass, Percent weight) {}
public enum AssetClass { EQUITY, BOND, CASH, DERIVATIVE, OTHER }
// core.fundamentals [제안]
public record FinancialStatements(Symbol symbol, ConsolidationBasis basis, List<FiscalPeriodFigures> periods, String sourceReceiptNo, Instant firstSeenAt) {}
public record FiscalPeriodFigures(FiscalPeriod period, Money revenue, Money grossProfit, Money operatingIncome, Money netIncome,
                                  Money eps, Money bps, Percent debtRatio, Percent roe) {}
public record DividendHistory(Symbol symbol, DividendCycle cycle, List<DividendPayment> payments /* 최신순 */, Percent averageAnnualYield,
                              List<YieldPoint> trailingYearYield /* 주간 TTM 수익률 */, Optional<UpcomingDividend> next) {}
public record DividendCycle(int timesPerYear, List<Month> paymentMonths) {}
public record DividendPayment(LocalDate paymentDate, LocalDate recordDate, Money perShare, Percent yieldAtPayment /* TTM 합 ÷ 지급일 종가 */) {}
public record YieldPoint(LocalDate weekEnding, Percent trailingYield) {}
public record UpcomingDividend(LocalDate recordDate, LocalDate exDividendDate, Optional<LocalDate> paymentDate, Optional<Money> perShare, Instant firstSeenAt) {}
public enum ConsolidationBasis { CONSOLIDATED, SEPARATE }
public enum ReportPeriod { ANNUAL, QUARTERLY }
```

- 어댑터: `engine.research.dart.DartFundamentalsAdapter`(KR), `engine.research.edgar.EdgarFundamentalsAdapter`(US). 계정 매핑 표는 어댑터 안에 두고 **연도별·업종별 학습 테스트**로 고정한다.
- 비율 계산은 `core`의 순수 함수(`FinancialRatios`)로 두고 `RoundingMode`를 명시한다. `Percent`는 비율(0.109)로 저장.
- 정정: 같은 `(symbol, period)`에 새 접수번호가 오면 새 버전으로 저장하고 `supersedes`로 연결. 화면은 최신본, 기준 시점 조회는 그 시점 판본.

## 6. 저장

| 표 | 열 | 비고 |
|---|---|---|
| `financial_statement` | `statement_id, market, code, basis, period_kind, fiscal_year, fiscal_quarter, filing_ref, supersedes_id, first_seen_at, figures_json` | 접수번호 단위 버전. 원본은 `financial_fact`(DART·EDGAR 공용) [확정 2026-09-25, [`docs/DB_SCHEMA.md`](DB_SCHEMA.md) 9장]. 배당 표의 키는 `market + code`, US용 `ex_date`·`declaration_date`·`distribution_type`·통화 추가 |
| `dividend_payment` | `symbol, payment_date, record_date, per_share, yield_at_payment, receipt_no, first_seen_at` | 결정 공시 단위, 최신순 표의 원천 |
| `dividend_yield_weekly` | `symbol, week_ending, trailing_dps, close, trailing_yield` | 1년 추이 그래프·평균 수익률 계산 |
| `dividend_upcoming` | `symbol, record_date, ex_date, payment_date, per_share, receipt_no, first_seen_at` | 결정 공시 기준 |
| `industry_profile` | `symbol, krx_sector, gics, rank_in_sector, sector_count, updated_at` | 일 1회 |
| `related_symbols` | F6과 공유(사용자 편집 포함, 동기화 대상) | |
| `etf_composition` | `symbol, as_of, index_name, manager, ter, net_assets, hedged, first_seen_at, holdings_json` | 기준일 단위 버전. 요약 문장은 `etf_digest(symbol, generated_at, text, sources_json)` |

## 7. 화면 (상세는 화면 설계 아티팩트 "종목 정보 서랍")

헤더(ⓘ 종목 정보 · 종목명 · "DART · 확인 시각" · ✕) → 탭 칩 다섯(공시 탭은 건수) → 탭 본문 → 바닥 줄(출처 · 정정 규칙). 재무제표 탭은 요약 3칸 + 표 + 출처 줄, 배당 탭은 요약 3칸 + 5년 표 + "다음 배당" + 설명, 산업군은 정의 목록 + 요약 + 토론 버튼, 관련 종목은 목록, 공시는 목록. 2번 영역 헤더의 "ⓘ 정보" 버튼은 열린 동안 강조색.

## 8. 예외

| 상황 | 동작 |
|---|---|
| DART 키 없음 | 서랍은 열리되 재무·배당·공시 탭에 "admin이 DART 키를 등록해야 합니다"(D17에서 필수 키라 드묾) |
| ETF·ETN | 재무제표 탭 숨김, 구성종목 탭 기본(3.6). 배당 탭은 분배금. PDF를 못 받으면 "구성종목 미제공" + 운용사 링크아웃 |
| 신규 상장(보고서 없음) | "아직 정기보고서가 없습니다" + 증권신고서 링크 |
| 금융업 | 업종별 항목 표로 교체 |
| 조회 실패 | 캐시 표시 + 확인 시각에 "실패" 표기, 알림 없음 |
| 미국 종목 배당 캘린더 부재(Massive 응답 없음) | 이력만 보이고 "다음 배당" 칸은 숨김 |

## 9. 테스트

- `FinancialRatios`: 영업이익률·부채비율·ROE 계산과 반올림(정확히 0.5 경계), 분모 0이면 `Optional.empty`.
- 배당: TTM 합 계산(정확히 12개월 경계 — 366일 전 지급분은 제외), 주기 추론(분기 4건·반기 2건·연 1건·월 12건, 특별배당이 섞이면 반올림), 평균 연 수익률(5년 미만이면 있는 해만), 액면분할 조정.
- DART 어댑터 학습 테스트(WireMock): 전체 재무제표 응답에서 표준 항목 추출(제조업·금융업 샘플), 정정본 버전 처리, `013` 결과 없음, `020` 한도 초과.
- EDGAR company facts 태그 매핑 샘플.
- 서랍 규칙(프론트 테스트): 오른쪽 열림 시 왼쪽 닫힘, 둘 다 열렸을 때 밀림 폭 = 합, 종목 변경 시 탭 유지.

## 10. 열린 항목

**사용자 결정**
1. ~~탭 다섯과 각 탭의 항목 승인~~ → 승인됨(2026-09-25). 추가 후보(지분·주주 구성·실적 컨센서스)는 후순위.
2. ~~마지막 탭 기억 여부~~ → 기억으로 확정(2026-09-25).
3. 배당 정보를 F7 제외 필터(배당락 직전 매수 회피 등)에 쓸지 — 지금은 정보만.

**외부 확인**
1. DART 엔드포인트명·파라미터(구현 시 키로 학습 테스트). 배당 API의 분기 배당 표현 방식.
4. ETF 구성종목 출처: KRX Open API의 납부자산구성내역(PDF) 제공 여부와 갱신 시각, 운용사별 CSV 형식, 미국 ETF의 N-PORT 지연·운용사 공시 이용 조건.
2. 토스 종목 정보에 업종(KRX)·GICS 필드가 있는지.
3. ~~미국 배당 캘린더 출처~~ → Massive dividends로 해결(2026-09-25). 남은 것: Massive 약관의 저장·표시 조건.

## 구현 현황

- **재무제표 탭(연간)**: 서랍은 재무제표 탭으로 열린다. `GET /fundamentals/financials`가 가장 최근 사업보고서의 3개년(매출액·매출총이익·영업이익·영업이익률·당기순이익·EPS·부채비율·ROE)을 준다. 연결이 없으면 별도, 지난해 보고서가 없으면 그 전해 것이다. 금융업은 매출액·매출총이익이 없어 줄표로 보인다. 분기 토글·연결/별도 토글·BPS·미국은 아직 없고, 데몬은 받은 값을 표가 아니라 메모리에 하루 기억한다.
- **미국 종목의 공시 탭**: 서랍을 연 종목만 그때 SEC 제출 목록을 받아 10분 기억한다(감시·알림 없음). 서식에 우리말 풀이를 붙여 보이고 SEC 접수 시각을 적는다. 최근 100건만 보이며 정정 연결은 없다.
- **공시 탭.** 서랍 틀(`StockInfoDrawer`), 2번 영역의 ⓘ 정보 버튼, ⌘I, 오른쪽 겹침 순서(|Main|종목 정보|급등락|)가 붙었고 나머지 네 탭은 자리만 있다(누를 수 없음). 그래서 지금은 공시 탭이 기본으로 열린다.
- 공시 목록은 `GET /disclosures?market&code&limit`(`api-disclosures`)이 공시 감시 저장소에서 최근 접수순 50건을 준다. 화면은 1분마다 다시 읽는다.
- 행: 분류 칩(악재·호재·재무·지분·안내·기타) · 제목(정정이면 `[정정]`) · 접수일 · 감지 시각(한국 시간) · "정정됨 → 날짜". 행을 누르면 DART 원문이 외부 브라우저에서 열린다. 정정본이 나온 원본은 흐리게 취소선으로 보인다.
- 설계와 다른 점: 미분류는 화면에서 "기타"로 표기한다. 헤더의 "DART · 확인 시각"과 바닥 줄의 가드레일 안내는 아직 없다(악재 → 자동 매수 제외 흐름이 6단계에 생기면 함께 넣는다). 미국 종목은 "준비 중" 안내만 보인다.

## Changes

| 날짜 | 변경 |
|---|---|
| 2026-12-02 | 구현 현황 추가(공시 탭, 서랍 틀, ⓘ 버튼·⌘I) |
| 2026-12-03 | 구현 현황에 재무제표 탭(연간), 미국 종목의 공시 탭 추가 |
| 2026-12-04 | 3.2 배당: 국내 출처를 배당 결정 공시 원문으로 확정, 날짜 기준을 배당기준일로 변경(사용자 결정, 결산배당은 공시에 지급일이 없음). 배당 탭 구현(국내) |
| 2026-12-04 | 3.3·3.4: 산업군·관련 종목 탭 구현(국내). 산업군은 한국표준산업분류 중분류, 순위·수익률은 같은 분류의 종목으로 직접 계산 |
| 2026-12-04 | 미국 종목의 재무제표(SEC company facts)와 배당(Massive) 구현. 배당금 전용 타입, 배당락일 표시 |
