-- V3.4: 공시 원문 수집의 진행 상태.
-- body_status 가 NULL 이면 아직 받아 보지 않은 공시임. DONE(본문을 지식 문서에 채움)·MISSING(출처에 원문 없음)·FAILED(받지 못함, 다시 받음).
-- 본문 자체는 knowledge_document.raw_text 에 두고 여기에는 상태만 둠.

ALTER TABLE kr_disclosure ADD COLUMN body_status TEXT;
ALTER TABLE kr_disclosure ADD COLUMN body_attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE kr_disclosure ADD COLUMN body_tried_at ${instant};

CREATE INDEX idx_kr_disclosure_body ON kr_disclosure (body_status, rcept_no);
