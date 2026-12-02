-- V3.2: 국민연금 해외주식 보유 자료(F13). 출처에서 다시 받을 수 있는 캐시이며 동기화하지 않음.

-- 출처가 공개한 자료 한 건. dataset_id 는 13F 접수번호 또는 연간 데이터셋 식별자.
CREATE TABLE pension_dataset (
    dataset_id    TEXT       NOT NULL PRIMARY KEY,
    source        TEXT       NOT NULL,
    as_of         ${date}    NOT NULL,
    title         TEXT       NOT NULL,
    amendment     ${bool}    NOT NULL DEFAULT 0,
    published_at  ${date}    NOT NULL,
    first_seen_at ${instant} NOT NULL
);

CREATE INDEX idx_pension_dataset_source ON pension_dataset (source, as_of);

-- 한 자료의 보유 종목 묶음. 같은 기준일에 정정 보고서가 오면 앞선 묶음의 is_current 를 0 으로 돌림.
CREATE TABLE pension_holdings_snapshot (
    snapshot_id              TEXT       NOT NULL PRIMARY KEY,
    dataset_id               TEXT       NOT NULL REFERENCES pension_dataset (dataset_id) ON DELETE CASCADE,
    content_hash             TEXT       NOT NULL,
    fetched_at               ${instant} NOT NULL,
    row_count                INTEGER    NOT NULL,
    total_valuation_amount   ${decimal},
    total_valuation_currency TEXT,
    is_current               ${bool}    NOT NULL DEFAULT 1
);

CREATE INDEX idx_pension_snapshot_dataset ON pension_holdings_snapshot (dataset_id);

CREATE TABLE pension_holding (
    snapshot_id        TEXT       NOT NULL REFERENCES pension_holdings_snapshot (snapshot_id) ON DELETE CASCADE,
    rank               INTEGER    NOT NULL,
    company_name       TEXT       NOT NULL,
    company_key        TEXT       NOT NULL,
    cusip              TEXT,
    shares             ${decimal},
    valuation_amount   ${decimal} NOT NULL,
    valuation_currency TEXT       NOT NULL,
    weight_ratio       ${decimal},
    stake_ratio        ${decimal},
    PRIMARY KEY (snapshot_id, rank)
);

CREATE INDEX idx_pension_holding_cusip ON pension_holding (cusip);
CREATE INDEX idx_pension_holding_company ON pension_holding (company_key);

-- 새 자료에서 감지한 변화. 알림의 원천. summary_json 은 차이 요약(편입·제외·변동 상위·총 평가액).
CREATE TABLE pension_holdings_change (
    change_id       TEXT       NOT NULL PRIMARY KEY,
    prev_dataset_id TEXT,
    new_snapshot_id TEXT       NOT NULL REFERENCES pension_holdings_snapshot (snapshot_id) ON DELETE CASCADE,
    kind            TEXT       NOT NULL,
    detected_at     ${instant} NOT NULL,
    summary_json    ${json}
);
