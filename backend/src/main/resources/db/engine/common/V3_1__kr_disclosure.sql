-- V3.1: 국내 공시 감시의 원본(DART 공시검색 한 줄).
-- DART는 접수 시각을 주지 않으므로 first_seen_at(우리가 처음 본 시각)이 기준 시점의 근거임.
-- 정정 공시는 새 행으로 넣고 supersedes_rcept_no 로 원본과 이음.
-- document_id 는 지식 저장소에 등록한 문서(상장 종목의 공시만). 물리 FK 를 두지 않음.

CREATE TABLE kr_disclosure (
    rcept_no            TEXT       NOT NULL PRIMARY KEY,
    corp_code           TEXT       NOT NULL,
    corp_name           TEXT       NOT NULL,
    stock_code          TEXT,
    report_nm           ${text}    NOT NULL,
    flr_nm              TEXT       NOT NULL,
    rcept_dt            ${date}    NOT NULL,
    rm                  TEXT       NOT NULL DEFAULT '',
    category            TEXT       NOT NULL,
    supersedes_rcept_no TEXT,
    first_seen_at       ${instant} NOT NULL,
    document_id         ${id},
    action_json         ${json}
);

CREATE INDEX idx_kr_disclosure_stock ON kr_disclosure (stock_code, rcept_dt);
CREATE INDEX idx_kr_disclosure_category ON kr_disclosure (category, first_seen_at);
CREATE INDEX idx_kr_disclosure_corp ON kr_disclosure (corp_code, rcept_no);
