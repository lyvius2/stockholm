-- V3.3: 국내 배당 결정 공시(현금ㆍ현물배당결정)의 원문에서 읽은 내용.
-- DART에 구조화된 배당 결정 자료가 없어 원문을 한 번 읽고 저장해 다시 받지 않음.
-- 배당기준일을 읽지 못한 공시도 행으로 남겨(record_date 가 NULL) 같은 원문을 되풀이해 받지 않게 함.
-- 정정 공시는 새 행이며, 같은 배당기준일·구분이면 접수번호가 늦은 행을 씀.

CREATE TABLE kr_dividend_decision (
    rcept_no            TEXT       NOT NULL PRIMARY KEY,
    corp_code           TEXT       NOT NULL,
    rcept_dt            ${date}    NOT NULL,
    kind                TEXT       NOT NULL,
    record_date         ${date},
    payment_date        ${date},
    common_per_share    ${decimal},
    preferred_per_share ${decimal},
    currency            TEXT       NOT NULL,
    first_seen_at       ${instant} NOT NULL
);

CREATE INDEX idx_kr_dividend_decision_corp ON kr_dividend_decision (corp_code, record_date);
