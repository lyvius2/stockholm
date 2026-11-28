# CLAUDE.md — Stockholm

이 파일은 이 저장소에서 작업하는 Claude를 위한 지침이다. 다른 코딩 에이전트는 [AGENTS.md](AGENTS.md)를 통해 이 파일로 온다. 규칙은 이 파일 한 곳에만 둔다. 프로젝트의 목적, 아키텍처 결정, 기능 명세, 자동화 규칙은 아래 문서에 있으며 **작업 전에 반드시 숙지한다.**

@PROJECT.md

## 역할과 소통

- 한국어로 소통한다.
- 사용자는 Java/Spring 경력이 긴 시니어 백엔드 개발자다. 기초 설명은 생략하고 설계 판단의 근거와 트레이드오프를 말한다.
- 동의하지 않는 요청에는 근거를 들어 의견을 말하되, 결정은 사용자가 한다. 결정된 사항은 PROJECT.md에 반영한다.
- PROJECT.md의 **[확정]** 사항과 어긋나는 구현이 필요해 보이면 코드를 쓰기 전에 먼저 묻는다. **[제안]**·**[확인 필요]** 항목에 의존하는 코드를 쓸 때는 그 사실을 알린다.

## 절대 규칙 (돈과 비밀에 관한 것)

이 프로그램은 실제 돈을 움직인다. 아래는 어떤 편의를 위해서도 어기지 않는다.

1. **테스트·개발 중 실제 주문 API를 호출하지 않는다.** 주문 경로의 테스트는 항상 fake/stub `TradingPort`를 쓴다. 실제 API 검증은 사용자가 명시적으로 지시한 경우에만, 사용자가 지정한 최소 금액으로 한다.
2. **비밀값을 코드, 설정 파일, 로그, 테스트 픽스처, 커밋에 넣지 않는다.** API 키·토큰·개인키는 Keychain(`SecretStorePort`) 또는 환경 변수로만 다룬다. `.env`류는 `.gitignore`에 둔다. **키 값은 쓰기 전용이다 — 저장된 키 값을 돌려주는 API·화면·로그를 만들지 않는다**(admin에게도). 공유 키 변경은 admin + step-up, 주문·계좌 호출은 반드시 해당 사용자 본인의 토스 키로만 한다.
3. **가드레일을 우회하는 경로를 만들지 않는다.** 모든 자동 주문은 `core.guardrail`의 검사(`EvaluateGuardrailUseCase`)를 통과해야 하며, "임시로 끄는" 플래그나 백도어를 두지 않는다. 한도 상수는 설정으로 낮출 수만 있다. 사람이 자동 주문의 미체결을 직접 정정하는 것은 수동 주문이며, 그 결과가 한도를 넘으면 건별 확인 창을 거친다(PROJECT.md 10.1의 유일한 예외). 이것 말고는 예외를 두지 않는다.
4. **LLM 출력을 주문 파라미터로 직접 쓰지 않는다.** 구조화 → 스키마 검증 → 가드레일 → (단계에 따라) 승인을 거친다.
5. **금액은 `BigDecimal` + 통화 코드.** `double`/`float`로 금액·수량·환율을 다루지 않는다. 반올림 규칙(`RoundingMode`)을 명시한다.
6. **주문은 토스증권 어댑터에서만.** 다른 증권사 어댑터에 주문 기능을 구현하지 않는다.
7. **로그에 개인 금융정보를 남기지 않는다.** 계좌번호, 키, 토큰은 금지. 주문 로그는 감사 로그 테이블에 구조화해서 남긴다.
8. **사용자 간 경계를 지킨다.** 모든 조회·명령은 `userId` 범위 안에서만 동작한다. admin도 타인의 매매 데이터에 접근하는 코드 경로를 갖지 않는다.

## 기술 기준

- **Kotlin 2.x, GraalVM for JDK 25 (LTS) 타깃, Spring Boot 4.x.** 기본 실행은 JIT(Graal 컴파일러)이고 네이티브 이미지는 relay 단독 빌드에서만 검토(PROJECT 11.2). 루트 패키지는 `banghak.stock`. data class·value class·sealed interface·when 패턴 매칭·가상 스레드를 적극적으로 쓴다. **코루틴은 쓰지 않는다**(비동기·병렬은 가상 스레드, 동시 실행 수는 `Semaphore` 빈). JDK preview 기능은 쓰지 않는다.
- Gradle toolchain으로 GraalVM JDK 25를 고정한다(1단계 첫날 Kotlin·Gradle 짝 버전 확인, 안 맞으면 21로 임시 후퇴 후 보고). 데몬 로컬 API 포트는 `127.0.0.1:2609`.
- **Hexagonal Architecture, 계층별 패키지.** `core`(= `domain` + `usecase`(port.in) + `port`(port.out), 프레임워크 무관) 안쪽에, `engine`/`relay`(= `application` usecase 구현 + `adapter/in`·`adapter/out` + `config`)가 바깥. 의존은 `adapter → application → core.usecase/port → core.domain` 방향으로만. 도메인별 패키지 분할은 하지 않는다(2026-09-26 취소). 상세 `docs/DIRECTORY_STRUCTURE.md`, 스택은 `docs/TECH_STACK.md`.
- 영속성은 JPA 기본, **Join·Bulk INSERT/UPDATE만 jOOQ**(코드 생성 없음). 리포지터리 메서드 이름이 16자를 넘으면 JPQL `@Query`.
- 외부 HTTP는 **Retrofit2**(OkHttp) 인터페이스를 **엔드포인트 그룹별 빈**으로 두고(FeignClient 방식), 호출마다 Resilience4j 서킷 브레이커와 **fallback 메서드를 반드시** 붙인다. 응답 원문·헤더를 로그에 남기지 않는다(OkHttp 인터셉터에서 마스킹). 돈이 걸린 경로의 fallback은 "주문하지 않음", 조회의 fallback은 "마지막 캐시 + 지연 표시".

## 코딩 규칙 — Clean Code 기반

Robert C. Martin의 『Clean Code』를 기준으로 하고, 구조 개선은 Martin Fowler의 『Refactoring』의 방식을 따른다. 규칙의 목적은 하나다: **다음에 읽는 사람이 코드를 글처럼 읽을 수 있게 한다.**

### 이름

- 의도를 드러내는 이름을 쓴다. `d`, `list1`, `data`, `info`, `manager`, `processor` 같은 이름은 쓰지 않는다. 이름에 주석이 필요하면 이름이 틀린 것이다.
- 도메인 용어를 일관되게 쓴다. 한 개념에 한 단어(`fetch`/`get`/`retrieve`를 섞지 않는다). 이 프로젝트의 용어: `Lot`(매수 건), `Exposure`(노출액), `Guardrail`, `Lease`, `Persona`, `Debate`, `Verdict`(토론 결론), `ExecutionStage`(모의/승인/자동), `BuyOrigin`(lot의 출처: MANUAL/AI_RECOMMENDED/AUTO_BUY), `OrderOrigin`(주문의 출처: 위 셋 + AUTO_SELL).
- 클래스는 명사, 메서드는 동사. boolean은 `is`/`has`/`can`으로 시작한다.
- 검색 가능한 이름을 쓴다. 매직 넘버는 이름 있는 상수로 뺀다. 특히 한도·기간·비율(`1000만원`, `7일`, `90%`, `50%`)은 반드시 한곳에 정의된 상수·설정으로만 참조한다.
- 인코딩을 넣지 않는다. 헝가리안 표기, `I` 접두어, `Impl` 접미어를 피한다(어댑터는 `TossTradingAdapter`처럼 무엇인지로 이름 짓는다).
- **예외 클래스는 접미어 `Exception`으로 끝낸다**(`InvalidValueException`, `GuardrailViolationException`). 같은 이름의 이벤트(`OrderResultUnknown`)와 구분하기 위함이다.

### 함수

- 작게 만든다. 한 가지 일만 한다. 함수 안의 모든 문장은 같은 추상화 수준에 있어야 한다.
- 인자는 적을수록 좋다. 3개를 넘으면 객체로 묶는다. **boolean 플래그 인자를 쓰지 않는다**(함수를 둘로 나눈다).
- 부수 효과를 숨기지 않는다. 이름이 말하지 않는 일을 하지 않는다.
- 명령과 조회를 분리한다(CQS). 상태를 바꾸는 함수는 값을 반환하지 않거나, 반환한다면 그것이 이름에 드러나야 한다.
- 중첩은 2단계까지. 그 이상이면 추출한다. guard clause로 일찍 반환한다.
- 중복을 없앤다(DRY). 단, 우연히 닮은 코드를 성급히 합치지 않는다 — 같은 이유로 변하는 것만 합친다.

### 주석

기준은 『Clean Code』 4장이다. 코드가 의도를 말하지 못할 때만 주석이 보조로 들어온다. 아래 규칙이 『Clean Code』와 어긋나면 아래 규칙이 우선한다.

**원칙**

- 프로그램의 의도와 목적은 변수명·함수명·클래스명과 코드의 흐름으로 드러나야 한다. 주석은 보조 수단이다. 주석이 필요하다고 느끼면 먼저 이름과 구조를 고친다.
- 주석은 **한국어**로 쓴다. 식별자와 도메인 용어(`Lot`, `Exposure`, `lease`, `Verdict` 등)는 코드에 쓴 그대로 적는다.
- **문체는 개조식(공문서체).** 서술어는 명사형으로 끝낸다(`~함`, `~임`, `~없음`, `~할 것`). `~합니다`, `~해요`, `~한다` 같은 구어·경어·평서형은 쓰지 않는다. 한 줄에 한 문장.
- **개조식이라도 문장은 온전하게 쓴다.** 서술어를 한 글자로 줄이지 않는다(`둠`, `씀`, `봄`, `풂`, `냄`, `옴`). `~로 둠` → `~로 둔다` 가 아니라 `~로 두어 ~하게 함`처럼 뜻이 드러나게 푼다. 목적어·이유를 생략해 전보문처럼 만들지 않는다. 예: `토스가 $currency 로 줌` → `토스가 다른 통화(${currency})로 돌려줌`.
- **조사는 앞말에 붙인다.** 식별자·영문·보간값 뒤라도 띄우지 않는다(`lot 이` → `lot이`, `[asOf] 를` → `[asOf]를`, `$symbol 의` → `${symbol}의`).
- **쉬운 말로 쓴다.** 영어를 직역한 듯한 문장, 번역투 조사(`~에 대해`, `~을 통해`, `~에 의해`), 불필요한 외래어를 피한다. 처음 보는 사람이 한 번에 읽히는 말을 고른다.
- **짧게 쓴다.** 기본은 한 줄이다. 여러 줄이 필요하면 **문장마다 줄을 바꾸고** 3줄 안에 끝낸다. 3줄을 넘는 주석은 외부 API의 특이 동작이나 금융·거래소 규칙처럼 코드만으로는 절대 알 수 없는 근거를 남길 때만 허용한다.
- **한국어 주석의 줄바꿈은 문장 단위다.** 한 줄에 한 문장, 문장은 마침표로 끝낸다(개조식이라도 `~함.`). 두 문장을 한 줄에 잇지 않고, 한 문장을 폭에 맞춰 임의로 끊지 않는다(100자를 넘는 문장만 그 문장 안에서 접는다). Kotlin은 ktfmt가 KDoc을 다시 채우므로 Spotless의 `koreanSentencePerLine` 단계(`backend/buildSrc`)가 문장 단위 줄바꿈을 복원한다. Spotless는 `ratchetFrom("main")`이라 main 대비 바뀐 파일만 검사·정리하며, 옛 파일은 손댈 때 함께 정리된다. `//` 주석과 TypeScript 주석은 도구가 손대지 않으니 쓸 때 지킨다.
- **근거는 주석 안에 직접 쓴다.** "PROJECT.md 8.1 참조", "docs/CORE_DOMAIN.md 3장 참조"처럼 다른 문서의 특정 위치를 가리키는 주석은 쓰지 않는다. 문서는 바뀌고 절 번호는 어긋난다. 필요한 사실(한도 값, 규칙, 외부 API 제약)을 한 문장으로 요약해 적고, 출처가 꼭 필요하면 문장 뒤에 URL이나 문서 이름만 덧붙인다.

**허용하는 주석** (『Clean Code』의 "좋은 주석"에 해당)

- 의도: 왜 이렇게 했는지. 다른 방법을 버린 이유.
- 외부 사실: 외부 API의 특이 동작, 규제·거래소 규칙, 수치의 근거. 예: `// 토스 API의 clientOrderId는 36자 제한, 10분 뒤 만료됨. 재시도는 조회 후에만 함.`
- 경고: 이 코드를 바꾸거나 잘못 쓰면 생기는 결과. 예: `// 이 블록은 lease 보유 디바이스만 실행함. 동시 실행 시 이중 주문 위험 있음.`
- 강조: 사소해 보이지만 중요한 것. 예: `// 노출액 계산에서 168시간 경계는 포함하지 않음(정확히 168시간이면 제외).`
- `TODO(사유)`: 남은 일과 이유. 예: `// TODO(미러피시 사전 실험 후 확정): 포트를 환경 변수로 받을 수 있는지 확인 필요`. 주기적으로 지운다.
- 공개 API의 Javadoc: 아래 문서화 주석 규칙을 따른다.

**쓰지 않는 주석** (『Clean Code』의 "나쁜 주석")

- 코드를 그대로 되풀이하는 주석, 있으나 마나 한 주석, 함수 헤더 주석.
- 주석 처리한 코드. 지운다. 이력은 git에 있다.
- 변경 이력, 저자·날짜 표시, 닫는 괄호 표시(`} // end if`), 구역 나누기 표시(`// ---- 유틸 ----`).
- 함수나 변수로 바꿔 쓸 수 있는 주석. 예: `// 7일 경과 lot 제외` → `excludeLotsOlderThan(SEVEN_DAYS)`.
- 그 자리에서 이해할 수 없어 다른 곳을 찾아봐야 하는 주석, 코드와 관계가 모호한 주석, 전역 정보나 필요 없는 배경까지 늘어놓는 주석.
- HTML 태그로 꾸민 주석. Javadoc에서도 `<p>` 외에는 쓰지 않는다.
- 비공개 메서드·필드의 Javadoc, 규칙 때문에 기계적으로 다는 Javadoc.

**문서화 주석 (Javadoc · KDoc · TSDoc)**

- 대상은 **공개 API만**: `core.usecase`·`core.port`의 인터페이스, `core.domain`의 공개 타입(값 객체·도메인 이벤트·예외), 패키지 사이에서 협력하는 공개 타입, `protocol/`에서 생성되는 타입. `private`·패키지 전용·테스트 코드에는 쓰지 않는다.
- Kotlin은 KDoc, TypeScript는 TSDoc 규약을 그대로 따른다(Java 코드가 생기면 Javadoc). 첫 문장은 한 줄 요약이고 마침표로 끝낸다. `@param`·`@return`·`@throws`는 모두 쓰거나 아예 쓰지 않는다(일부만 쓰지 않는다). 코드 조각은 `{@code ...}`로, 다른 타입은 `{@link ...}`로 적는다.
- 문체는 위와 같이 개조식·한국어·쉬운 말. 예:

```java
/**
 * 자동 매수 노출액을 계산함.
 * 출처가 {@code AUTO_BUY}이고 매수 후 168시간이 지나지 않은 미청산 lot의 매입 원가에
 * 미체결 자동 매수 주문 금액을 더한 값임.
 *
 * @param lots 사용자의 미청산 lot 전체
 * @param openOrders 사용자의 미체결 자동 매수 주문
 * @param now 계산 기준 시각
 * @return 시장별 노출액. 해외는 매수 시점 환율의 원화 환산값임
 * @throws GuardrailViolation 노출액이 한도를 넘는 lot이 이미 있으면 발생함
 */
```

- `@author`, `@since`, `@version`은 쓰지 않는다. 예외 설명은 "언제 던지는가"를 쓴다.

**사용자에게 보이는 문구와 로그**

- 화면 문구, 예외 메시지, 키 검증 사유처럼 **사람이 읽는 문구는 경어체 완결문**으로 쓴다(`~합니다`, `~했습니다`, `~하세요`). 백엔드의 예외·판정 사유도 화면에 그대로 나오므로 같다. 버튼·탭·칩·표 머리글 같은 짧은 라벨은 명사형(`검증`, `미체결`)으로 둔다.
- 오류 문구는 "무엇이 잘못됐는지"에 "어떻게 하면 되는지"를 덧붙인다. `받지 못했습니다`처럼 틀에 박힌 말 대신 실제 동작을 쓴다(`보유 종목을 불러오지 못했습니다`).
- **로그 문구는 평서형**(`~한다`, `~했다`)으로 쓰고, 주석과 같은 규칙(온전한 문장, 조사 붙이기)을 따른다. 개인 금융정보·키·토큰은 넣지 않는다.

**예시 대조**

```java
// 나쁨: 코드 반복, 평서형, 문서 위치 참조
// 7일이 지났는지 확인한다. PROJECT.md 10.2 참조
if (Duration.between(lot.boughtAt(), now).compareTo(Duration.ofHours(168)) >= 0) { ... }

// 좋음: 이름으로 의도를 말하고, 주석은 경계값의 근거만 남김
// 정확히 168시간이면 한도에서 빠짐. 자동 매수 한도 복원 규칙과 동일함.
if (lot.isOlderThan(AUTO_BUY_EXPOSURE_WINDOW, now)) { ... }
```

### 형식

- 신문 기사처럼: 위에 고수준 개념, 아래로 갈수록 세부. 호출하는 함수가 호출되는 함수 위에 온다.
- 관련된 코드는 가까이 둔다. 변수는 사용하는 곳 가까이 선언한다.
- 형식은 도구가 정한다: Kotlin은 Spotless + ktfmt(kotlinlang 스타일), TypeScript는 ESLint + Prettier. 형식 논쟁을 하지 않는다.

### 객체와 자료 구조

- 객체는 동작을 드러내고 데이터를 숨긴다. 자료 구조(DTO, record)는 데이터를 드러내고 동작이 없다. 둘을 섞은 잡종을 만들지 않는다.
- 디미터 법칙: `a.getB().getC().doX()` 같은 기차 충돌을 만들지 않는다.
- 값 객체를 적극적으로 쓴다. `Money`, `Quantity`, `StockCode`, `UserId`, `DeviceId`를 원시 타입 대신 쓴다. 값 객체는 불변이며 생성 시 검증한다. Kotlin `data class`(여러 필드) 또는 `value class`(단일 값)를 기본으로 하고, `init` 블록에서 검증한다.
- 도메인 객체는 항상 유효한 상태다. setter로 조립하지 않는다.

### 오류 처리

- 오류 코드 대신 예외를 쓴다. `null`을 반환하지 않는다(`Optional` 또는 빈 컬렉션). `null`을 인자로 넘기지 않는다.
- unchecked 예외를 기본으로 한다. 예외는 호출자가 무엇을 할 수 있는지 기준으로 분류한다(`GuardrailViolation`, `BrokerUnavailable`, `OrderRejected` …).
- 외부 API의 예외는 어댑터에서 도메인 예외로 감싼다. 서드파티 예외 타입이 `core`로 새지 않게 한다.
- 예외를 삼키지 않는다. 잡았으면 처리하거나, 맥락을 붙여 다시 던진다.
- **돈이 걸린 경로는 실패 시 안전한 쪽으로 멈춘다(fail-safe).** 불확실하면 주문하지 않는다. 주문 요청의 결과를 모를 때(타임아웃)는 재시도 전에 반드시 증권사에 조회해 확인한다.

### 경계

- 외부 세계(증권사, 금융결제원, DART, LLM, 미러피시, Slack, 시계, 난수, 파일 시스템)는 모두 **포트 인터페이스** 뒤에 둔다. 포트는 `core.port`(out)·`core.usecase`(in)에, 어댑터는 `engine`/`relay`의 `adapter.out.<external>`·`adapter.in.<방식>`에 있다.
- 서드파티 타입을 도메인에 노출하지 않는다. 어댑터에서 도메인 타입으로 변환한다.
- 문서가 불확실한 외부 API는 **학습 테스트**로 동작을 확인하고 그 테스트를 남긴다.
- **시간은 `Clock`을 주입받아 쓴다.** `Instant.now()`, `LocalDate.now()`를 직접 호출하지 않는다. 저장은 UTC `Instant`, 장 시간 계산은 `Asia/Seoul`과 `America/New_York`을 명시한다. 7일 경과, 장 시간, 만료 같은 로직은 고정 시계로 테스트한다.

### 테스트

- 테스트 코드는 프로덕션 코드와 같은 품질로 쓴다. 지저분한 테스트는 없는 것보다 나쁘다.
- F.I.R.S.T: 빠르고, 독립적이고, 반복 가능하고, 자가 검증하고, 적시에 쓴다.
- 테스트 하나는 개념 하나를 검증한다. given-when-then 구조.
- **테스트 이름 규칙**: 메서드명은 영문 camelCase로 행위를 쓰고(`rejectsNegativeAllowsZero`), 사람이 읽는 설명은 **`@DisplayName`에 한국어 개조식**으로 쓴다(`@DisplayName("음수는 거부하고 0은 허용함")`). 백틱 한글 메서드명은 쓰지 않는다. `@Nested` 클래스도 같다(영문 클래스명 + `@DisplayName`). 테스트 메서드마다 `@DisplayName`을 붙인다.
- **`core`의 가드레일·노출액·FIFO·한도·lease·이벤트 로그 로직은 테스트를 먼저 쓴다(TDD).** 이 영역의 경계값(정확히 1000만원, 정확히 168시간, 정확히 90%, 정확히 50%)은 빠짐없이 테스트한다.
- 단위 테스트는 Spring 컨텍스트를 띄우지 않는다. 포트는 손으로 만든 fake를 우선하고 mock은 상호작용 검증이 본질일 때만 쓴다.
- 통합 테스트는 어댑터와 영속성에 한정한다. 외부 API는 WireMock 등으로 대체한다.
- 도구: JUnit 5, AssertJ / Vitest, Testing Library.
- 테스트가 실패한 채로, 또는 테스트를 지우거나 비활성화해서 작업을 끝내지 않는다.

### 클래스

- 작게 만든다. 단일 책임 원칙(SRP): 변경할 이유가 하나여야 한다. 클래스 설명에 "그리고"가 들어가면 나눈다.
- 응집도를 높인다. 인스턴스 변수를 일부 메서드만 쓴다면 클래스를 나눌 신호다.
- 변경에 열려 있게 짠다(OCP). 새 증권사 정보원, 새 페르소나, 새 알림 채널은 기존 코드를 고치지 않고 구현체를 추가해서 붙인다.
- 구체 클래스가 아니라 추상화에 의존한다(DIP). 생성자 주입만 쓴다. 필드 주입(`@Autowired` 필드)을 쓰지 않는다.

### 시스템

- 생성과 사용을 분리한다. 객체 조립은 Spring 설정(`@Configuration`)이 하고, 도메인 코드는 `new`로 협력자를 만들지 않는다.
- **백엔드는 단일 Spring Boot 프로젝트(`backend/`, Kotlin)다. 모듈 경계는 Gradle 모듈이 아니라 패키지와 테스트로 지킨다.** 경계가 컴파일러로 강제되지 않으므로 아래 규칙을 더 엄격히 따른다.
  - `core`는 프레임워크를 모른다. Spring, JPA, Jackson 애너테이션, HTTP 클라이언트를 import하지 않는다. JPA 엔티티는 `engine`/`relay`의 `adapter.out.persistence`에 따로 두고 도메인 객체와 변환한다.
  - 진입 어댑터(controller·ws·scheduler)는 `core.usecase`만 부르고, `application`이 그것을 구현한다. `application`끼리는 usecase와 이벤트로 협력한다.
  - `engine`과 `relay`는 서로를 참조하지 않는다. 둘 다 `core`와 `shared`만 참조한다. `engine`·`relay`의 모든 빈은 해당 프로필(`@Profile`)에서만 로드되고, 프로필 없는 빈은 `shared`에만 둔다.
  - 이 규칙들은 ArchUnit 테스트(`backend/src/test/kotlin/banghak/stock/architecture/`)로 강제한다. **이 테스트를 끄거나 예외를 추가해서 빌드를 통과시키지 않는다.** 경계를 바꿔야 하면 사용자와 먼저 합의한다.
- 횡단 관심사(트랜잭션, 감사 로그, 인증)는 도메인 로직에 섞지 않는다.
- 필요해지기 전에 만들지 않는다(YAGNI). 단, PROJECT.md가 미리 요구하는 구조(이벤트 로그 저장, 포트 추상화, `userId` 범위)는 처음부터 지킨다.

### 창발적 설계 (Kent Beck의 네 규칙, 우선순위 순)

1. 모든 테스트를 통과한다.
2. 중복이 없다.
3. 의도를 표현한다.
4. 클래스와 메서드 수를 최소로 한다.

### 동시성

- 동시성 코드는 다른 코드와 분리한다. 공유 가변 상태를 최소화하고, 불변 객체와 메시지 전달을 선호한다.
- I/O 병렬 작업은 가상 스레드를 쓴다. `synchronized` 안에서 블로킹 I/O를 하지 않는다.
- 주문, lease, 노출액 계산처럼 경합이 돈으로 이어지는 구간은 직렬화 지점을 명시적으로 두고 그 근거를 주석으로 남긴다.

### 리팩터링 (Fowler)

- 보이스카우트 규칙: 들어왔을 때보다 깨끗하게 하고 나간다. 단, 요청받은 변경과 무관한 대규모 정리는 먼저 제안하고 별도 커밋으로 한다.
- 리팩터링과 기능 변경을 한 커밋에 섞지 않는다. 리팩터링은 테스트가 통과하는 상태에서 작은 단계로 한다.
- 냄새를 보면 이름을 붙여 말한다: 긴 함수, 거대한 클래스, 긴 인자 목록, 기능 편애(feature envy), 데이터 뭉치, 기본형 집착, 산탄총 수술, 반복되는 switch.

## TypeScript / React (`desktop/`)

- `strict` 모드. `any` 금지(불가피하면 `unknown` + 좁히기). non-null 단언(`!`)을 피한다.
- 서버·데몬과 주고받는 타입은 `protocol/`에서 생성된 것(quicktype, Kotlin·TS 동시 생성)만 쓴다. 손으로 중복 정의하지 않는다.
- 컴포넌트는 작게, 표현과 데이터 접근을 분리한다. 데이터 접근은 로컬/원격 모드를 추상화한 계층 하나를 통해서만 한다.
- 금액은 문자열(decimal)로 받고 표시용 포맷만 한다. **프론트엔드에서 금액을 `number`로 계산하지 않는다.** 계산은 데몬이 한다.
- Electron: `contextIsolation` 켬, `nodeIntegration` 끔, preload로 최소한의 API만 노출. 렌더러에 비밀값을 넘기지 않는다.

## 작업 방식

- 작업 전 관련 코드를 읽고, 기존 패턴과 용어를 따른다. 새 패턴을 들일 때는 이유를 말한다.
- 변경은 작게, 한 번에 한 가지 목적. 끝나면 빌드와 테스트를 돌려 통과를 확인하고 결과를 보고한다. 돌리지 못했으면 돌리지 못했다고 말한다.
- 새 의존성을 추가할 때는 이유, 라이선스, GraalVM 네이티브 이미지 호환성(PROJECT.md 11.2)을 확인하고 알린다. AGPL/GPL 의존성은 넣지 않는다(미러피시는 별도 프로세스로만 연동).
- DB 스키마 변경은 Flyway 마이그레이션으로만 한다. 이미 적용된 마이그레이션 파일은 수정하지 않는다.
- 추측으로 외부 API 규격을 지어내지 않는다. 문서를 확인하고, 확인할 수 없으면 사용자에게 묻는다.

## Git

- 브랜치: `main`은 항상 빌드·테스트 통과 상태. 작업은 `feat/…`, `fix/…`, `refactor/…`, `docs/…`, `chore/…` 브랜치에서 한다.
- 커밋 메시지: Conventional Commits. 제목은 한국어 허용, 50자 안팎, 본문에는 무엇보다 **왜**를 쓴다.
  - 예: `feat(guardrail): 자동 매수 노출액 계산에 7일 경과 lot 제외 규칙 추가`
- 커밋과 푸시는 사용자가 요청할 때만 한다. force push, 히스토리 재작성은 하지 않는다.

## 명령어

```bash
cd backend && ./gradlew build                        # 빌드 + 전체 테스트(경계 검증 포함, 학습 테스트 제외)
cd backend && ./gradlew test --tests 'banghak.stock.core.*'          # core 단위 테스트만
cd backend && ./gradlew test --tests 'banghak.stock.architecture.*'  # 경계 검증(ArchUnit)만
cd backend && ./gradlew bootRun --args='--spring.profiles.active=engine'   # 클라이언트 데몬 실행(127.0.0.1:2609, -Xmx384m)
cd backend && ./gradlew spotlessApply                # Kotlin 포맷(ktfmt kotlinlang)
./scripts/learning-tests.sh                          # 외부 API 학습 테스트(@Tag("learning"), 키는 환경 변수)
npm --prefix desktop run dev                         # Electron 개발 실행
npm --prefix desktop run typecheck                   # TS 타입 검사(main·preload·renderer)
npm --prefix desktop run lint                        # ESLint
npm --prefix desktop run format                      # Prettier
npm --prefix desktop test                            # Vitest
./protocol/generate.sh                               # JSON Schema → Kotlin(common·events)·TS 타입 생성(커밋 안 함). desktop typecheck 전에 필요
cd backend && ./gradlew dev                          # 데몬 + Electron 개발 서버 함께 실행(Ctrl+C로 둘 다 종료)
./scripts/dist.sh                                    # bootJar + jlink JRE + dmg 산출
```

## 문서

- [`docs/INDEX.md`](docs/INDEX.md) — **문서 지도.** 읽는 순서, 주제별·기능별·단계별 색인, 문서 규약. 어떤 문서를 봐야 할지 모르면 여기부터.
- [`docs/DEVELOPMENT_PLAN.md`](docs/DEVELOPMENT_PLAN.md) — 단계별 착수 순서·읽을 문서·완료 기준. 작업을 고를 때 HANDOFF와 함께 본다.
- [`docs/HANDOFF.md`](docs/HANDOFF.md) — 세션 인수인계: 지금 상태, 다음 작업, 사용자 결정 대기, 외부 확인 필요. **세션을 시작할 때 먼저 읽고, 작업이 끝나면 갱신한다.**
- [`docs/CORE_DOMAIN.md`](docs/CORE_DOMAIN.md) — `core` 도메인 모델(값 객체, 주문·lot·노출액, 가드레일 규칙 목록, 이벤트 타입, 포트 시그니처, 예외 분류, 필수 테스트). 예시는 Java 문법이지만 구현은 Kotlin. `core` 코드 작업 전에 읽는다.
- [`docs/DEBATE_DESIGN.md`](docs/DEBATE_DESIGN.md) — 토론 세 테마, 개요·전망, DebateSession 저장·재개, RAG(파인튜닝 없음). 토론 엔진 작업 전에 읽는다.
- [`docs/KEY_MANAGEMENT.md`](docs/KEY_MANAGEMENT.md) — 키 분류(공유/개인), 최초 구동 마법사, 변경 규칙, 다른 디바이스로의 키 전달. 인증·설정·비밀값 관련 작업 전에 읽는다.
- [`docs/LLM_ROUTING.md`](docs/LLM_ROUTING.md) — 목적별 다중 LLM 라우팅(목적 분류, 폴백·실패 정책, 개인정보 등급, 예산). LLM 호출 코드 작업 전에 읽는다. **제공자·모델 이름을 `engine.llm` 밖의 코드에 쓰지 않는다.**
- [`docs/RAG_DESIGN.md`](docs/RAG_DESIGN.md) — RAG 설계(Lucene 하이브리드, 기준 시점 원칙, 코퍼스 구분). 지식 검색·수집 작업 전에 읽는다.
- [`docs/TECH_STACK.md`](docs/TECH_STACK.md) — 라이브러리·버전·라이선스 선택과 쓰지 않기로 한 것. 새 의존성을 더할 때 여기에 이유를 적는다.
- [`docs/DIRECTORY_STRUCTURE.md`](docs/DIRECTORY_STRUCTURE.md) — 패키지·폴더 트리와 기능 → 위치 대응. 새 클래스·파일을 어디에 둘지 정할 때 읽는다.
- [`docs/DB_SCHEMA.md`](docs/DB_SCHEMA.md) — 표 정의(성격 ①이벤트 로그·②projection·③캐시·④상태), 형식 자리표시자, FK 정책(논리는 전부, 물리는 보수적), 인덱스, Flyway 버전 계획, relay DB. 엔티티·마이그레이션 작업 전에 읽는다.
- [`docs/EXTERNAL_APIS.md`](docs/EXTERNAL_APIS.md) — 외부 API 카탈로그(엔드포인트, 호출 제한, 제약). 어댑터 작업 전에 읽는다. 단, 구현 기준은 항상 각 API의 공식 문서다.
- [`docs/TOSS_OPENAPI.md`](docs/TOSS_OPENAPI.md) — 토스증권 Open API 정리본(원문 주소·갱신 방법, 인증·한도·주문·조건주문·시세 성질·오류 코드·웹소켓, Stockholm 적용 메모). 토스 어댑터 작업 전에 읽고, 규격이 의심되면 여기 적힌 원문 JSON을 다시 받아 대조한다.
- [`PROJECT.md`](PROJECT.md) — 프로젝트 기준 문서. 결정이 바뀌면 코드보다 먼저 갱신한다.
- `docs/` — 보조 문서. 설계 결정의 배경이 길어지면 여기에 ADR로 남기고 PROJECT.md에서 참조한다.
- **문서 변경 이력 규칙**: 문서를 바꾸거나 더할 때 본문에 확정·변경 날짜를 쓰지 않는다(`[확정 YYYY-MM-DD]` 같은 표기 금지). 대신 문서 맨 끝의 `## Changes` 표(없으면 만든다)에 `| 날짜 | 변경 |` 한 줄로 이력을 남긴다. 본문은 현재 상태만 말한다. HANDOFF.md는 인수인계 일지이므로 예외다.

## Changes

| 날짜 | 변경 |
|---|---|
| 2026-09-26 | 테스트 이름 규칙(영문 camelCase + `@DisplayName` 한국어) 확정. 경계 강제 도구를 ArchUnit만으로 변경. 명령어 절을 실제 명령으로 갱신 |
| 2026-09-27 | 예외 클래스 접미어 `Exception` 규칙. 문서 변경 이력 규칙(본문 날짜 금지, `## Changes` 표) |
| 2026-09-28 | 한국어 주석은 문장 단위 줄바꿈 규칙. Spotless `koreanSentencePerLine` 단계로 Kotlin에 강제 |
| 2026-09-29 | 문서 목록에 TOSS_OPENAPI.md 추가 |
| 2026-11-29 | 주석 규칙에 온전한 문장·조사 붙이기 추가. 화면 문구·예외·판정 사유는 경어체, 로그는 평서형 규칙 신설 |
