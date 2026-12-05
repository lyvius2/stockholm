-- V3.5: 종목·일자 단위의 수급 기록(투자자별 순매수·외국인 보유·공매도·신용·프로그램).
-- 토스 수급 조회를 받을 때마다 그대로 덮어 씀(장중 잠정치가 저녁에 확정치로 바뀜).
-- 지표가 늘어날 수 있어 값은 metrics_json 한 열에 두고, 조회는 항상 종목·기간 단위로 함.

CREATE TABLE sentiment_snapshot (
    market        TEXT       NOT NULL,
    code          TEXT       NOT NULL,
    snapshot_date ${date}    NOT NULL,
    metrics_json  TEXT       NOT NULL,
    fetched_at    ${instant} NOT NULL,
    PRIMARY KEY (market, code, snapshot_date)
);
