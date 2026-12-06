-- V4: LLM 경로와 사용 원장.
-- llm_route는 목적(과 페르소나)마다 시도할 제공자·모델의 순서(admin 설정).
-- scope는 설치 공통이면 'INSTALL', 디바이스별 덮어쓰기면 디바이스 식별자이고 persona_id는 공통이면 빈 문자열.
-- llm_usage는 제공자를 실제로 부른 기록의 추가 전용 원장이며 프롬프트와 답의 내용은 담지 않음.

CREATE TABLE llm_route (
    scope      TEXT       NOT NULL,
    purpose    TEXT       NOT NULL,
    persona_id TEXT       NOT NULL DEFAULT '',
    chain_json ${json}    NOT NULL,
    updated_at ${instant} NOT NULL,
    updated_by ${id},
    PRIMARY KEY (scope, purpose, persona_id)
);

CREATE TABLE llm_usage (
    usage_id      ${id}      NOT NULL PRIMARY KEY,
    user_id       ${id}      NOT NULL,
    purpose       TEXT       NOT NULL,
    persona_id    TEXT,
    provider      TEXT       NOT NULL,
    model         TEXT       NOT NULL,
    input_tokens  INTEGER    NOT NULL,
    output_tokens INTEGER    NOT NULL,
    cached_tokens INTEGER    NOT NULL,
    cost_amount   TEXT,
    cost_currency TEXT,
    latency_ms    INTEGER    NOT NULL,
    success       INTEGER    NOT NULL,
    sensitivity   TEXT       NOT NULL,
    occurred_at   ${instant} NOT NULL
);
CREATE INDEX idx_llm_usage_user_occurred ON llm_usage (user_id, occurred_at);
CREATE INDEX idx_llm_usage_occurred ON llm_usage (occurred_at);
