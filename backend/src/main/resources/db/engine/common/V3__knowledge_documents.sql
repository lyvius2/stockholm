-- V3: 지식 검색(RAG)의 원문 저장소. Lucene 색인은 이 표에서 언제든 다시 만드는 파생물이라 DB에 두지 않음.
-- 공시·재무·배당·연기금 표는 각 기능을 지을 때 V3_1부터 소버전으로 더함.

-- 검색 대상 글 한 건. first_seen_at(우리가 처음 수집한 시각)이 기준 시점 검색의 기준임.
-- scope = USER 인 행은 주인(user_id)이 반드시 있음.
CREATE TABLE knowledge_document (
    document_id        ${id}      NOT NULL PRIMARY KEY,
    scope              TEXT       NOT NULL,
    user_id            ${id},
    doc_type           TEXT       NOT NULL,
    grade              TEXT       NOT NULL,
    source             TEXT       NOT NULL,
    url                ${text},
    title              ${text}    NOT NULL,
    market             TEXT,
    published_at       ${instant} NOT NULL,
    first_seen_at      ${instant} NOT NULL,
    backfilled         ${bool}    NOT NULL DEFAULT 0,
    content_hash       TEXT       NOT NULL,
    simhash            TEXT,
    dup_group_id       ${id},
    duplicate_count    INTEGER    NOT NULL DEFAULT 0,
    supersedes_id      ${id},
    raw_text           ${text},
    summary            ${text},
    sentiment_label    TEXT,
    engagement_likes   INTEGER,
    engagement_replies INTEGER,
    language           TEXT,
    raw_purged_at      ${instant},
    index_excluded_at  ${instant},
    created_at         ${instant} NOT NULL,
    CHECK (scope <> 'USER' OR user_id IS NOT NULL)
);

CREATE INDEX idx_knowledge_document_scope ON knowledge_document (scope, user_id, published_at);
CREATE INDEX idx_knowledge_document_source ON knowledge_document (source);
CREATE INDEX idx_knowledge_document_hash ON knowledge_document (content_hash);
CREATE INDEX idx_knowledge_document_type ON knowledge_document (doc_type, first_seen_at);

-- 문서와 종목의 연결. basis 는 연결 근거(TITLE·BODY·ISSUER).
CREATE TABLE knowledge_symbol (
    document_id ${id} NOT NULL REFERENCES knowledge_document (document_id) ON DELETE CASCADE,
    market      TEXT  NOT NULL,
    code        TEXT  NOT NULL,
    basis       TEXT  NOT NULL,
    PRIMARY KEY (document_id, market, code)
);

CREATE INDEX idx_knowledge_symbol_stock ON knowledge_symbol (market, code);

-- 문서별 색인 상태. bm25_indexed_at 이 비어 있으면 색인 대기임.
CREATE TABLE index_status (
    document_id       ${id}      NOT NULL PRIMARY KEY REFERENCES knowledge_document (document_id) ON DELETE CASCADE,
    bm25_indexed_at   ${instant},
    vector_indexed_at ${instant},
    embedding_model   TEXT,
    error             ${text}
);

CREATE INDEX idx_index_status_pending ON index_status (bm25_indexed_at);

-- 종목 이름·별칭 사전. 뉴스처럼 종목코드가 없는 글을 종목에 잇는 데 사용함.
CREATE TABLE symbol_alias (
    alias      TEXT       NOT NULL PRIMARY KEY,
    market     TEXT       NOT NULL,
    code       TEXT       NOT NULL,
    source     TEXT       NOT NULL,
    updated_at ${instant} NOT NULL
);

CREATE INDEX idx_symbol_alias_stock ON symbol_alias (market, code);
