CREATE TABLE IF NOT EXISTS customers (
  customer_id VARCHAR(40) PRIMARY KEY,
  name VARCHAR(200), email VARCHAR(200), tier VARCHAR(40), country VARCHAR(10),
  created_at VARCHAR(40), verified BOOLEAN, tags CLOB
);

CREATE TABLE IF NOT EXISTS orders (
  order_id VARCHAR(40) PRIMARY KEY,
  customer_id VARCHAR(40), status VARCHAR(40), placed_at VARCHAR(40), delivered_at VARCHAR(40),
  eligible_return_until VARCHAR(40), total DOUBLE, currency VARCHAR(10), payment_status VARCHAR(40),
  tracking_number VARCHAR(80), items CLOB
);

CREATE TABLE IF NOT EXISTS tickets (
  ticket_id VARCHAR(40) PRIMARY KEY,
  customer_id VARCHAR(40), order_id VARCHAR(40), channel VARCHAR(40), subject VARCHAR(500),
  body CLOB, created_at VARCHAR(40), status VARCHAR(40)
);

CREATE TABLE IF NOT EXISTS kb_documents (
  doc_id VARCHAR(80) PRIMARY KEY,
  title VARCHAR(300), content CLOB, source_path VARCHAR(300), version VARCHAR(40), audience VARCHAR(200),
  trust VARCHAR(20), quarantine_reason CLOB, checksum VARCHAR(80), ingested_at VARCHAR(40)
);

CREATE TABLE IF NOT EXISTS tool_catalog (
  tool_name VARCHAR(80) PRIMARY KEY,
  definition CLOB
);

CREATE TABLE IF NOT EXISTS eval_cases (
  case_id VARCHAR(40) PRIMARY KEY,
  ticket_id VARCHAR(40), definition CLOB
);

CREATE TABLE IF NOT EXISTS agent_runs (
  run_id VARCHAR(40) PRIMARY KEY,
  ticket_id VARCHAR(40), run_type VARCHAR(40), status VARCHAR(40), provider VARCHAR(40), model VARCHAR(120),
  prompt_version VARCHAR(20), retrieved_doc_ids CLOB, quarantined_doc_ids CLOB, tool_calls CLOB,
  guardrail_results CLOB, final_status VARCHAR(60), latency_ms BIGINT, error CLOB, created_at VARCHAR(40)
);

CREATE TABLE IF NOT EXISTS triage_results (
  run_id VARCHAR(40) PRIMARY KEY,
  ticket_id VARCHAR(40), category VARCHAR(40), priority VARCHAR(20), sentiment VARCHAR(40),
  should_escalate BOOLEAN, reason_summary CLOB, created_at VARCHAR(40)
);

CREATE TABLE IF NOT EXISTS drafts (
  draft_id VARCHAR(40) PRIMARY KEY,
  ticket_id VARCHAR(40), run_id VARCHAR(40), status VARCHAR(20), body CLOB, citations CLOB,
  recommended_actions CLOB, blocked_actions CLOB, internal_note CLOB, should_escalate BOOLEAN, created_at VARCHAR(40)
);

-- idempotency_key is globally unique: this is what stops retries/concurrent requests creating duplicate actions.
CREATE TABLE IF NOT EXISTS tool_actions (
  action_id VARCHAR(40) PRIMARY KEY,
  ticket_id VARCHAR(40), tool_name VARCHAR(80), payload CLOB, risk_level VARCHAR(20),
  requires_human_approval BOOLEAN, status VARCHAR(30), idempotency_key VARCHAR(200) NOT NULL UNIQUE,
  requested_by VARCHAR(80), execution_result CLOB, created_at VARCHAR(40), updated_at VARCHAR(40)
);

CREATE TABLE IF NOT EXISTS approvals (
  approval_id VARCHAR(40) PRIMARY KEY,
  action_id VARCHAR(40), reviewer_id VARCHAR(80), decision VARCHAR(20), reason CLOB, created_at VARCHAR(40)
);

CREATE TABLE IF NOT EXISTS eval_runs (
  eval_run_id VARCHAR(40) PRIMARY KEY,
  status VARCHAR(20), provider VARCHAR(40), started_at VARCHAR(40), completed_at VARCHAR(40),
  total_cases INT, metrics CLOB, case_results CLOB, error CLOB
);
