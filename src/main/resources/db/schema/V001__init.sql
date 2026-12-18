-- jiaoyi-ai-build 第一阶段结构（MySQL 5.7+ / 8.0，InnoDB，UTC 时间）
-- 本项目不使用 Flyway/Liquibase；发布时由 DBA 按版本顺序执行本脚本。
-- 特性说明：不使用需要 MySQL 8 才有的 SKIP LOCKED / 窗口函数；通过 InnoDB 行锁保证互斥。

CREATE TABLE IF NOT EXISTS organization (
    id BIGINT NOT NULL AUTO_INCREMENT,
    region_code VARCHAR(32) NOT NULL,
    name VARCHAR(120) NOT NULL,
    org_type VARCHAR(16) NOT NULL,
    credit_code VARCHAR(32) NOT NULL,
    enabled TINYINT NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_org_credit_code (credit_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS sys_user (
    id BIGINT NOT NULL AUTO_INCREMENT,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    role VARCHAR(20) NOT NULL,
    org_id BIGINT NOT NULL,
    enabled TINYINT NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_username (username),
    CONSTRAINT fk_user_org FOREIGN KEY (org_id) REFERENCES organization (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tender_project (
    id BIGINT NOT NULL AUTO_INCREMENT,
    project_no VARCHAR(40) NOT NULL,
    region_code VARCHAR(32) NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    purchaser_org_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_project_no (project_no),
    CONSTRAINT fk_project_purchaser FOREIGN KEY (purchaser_org_id) REFERENCES organization (id),
    CONSTRAINT fk_project_creator FOREIGN KEY (created_by) REFERENCES sys_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 第一阶段每个项目只有一个标段（lot_no 固定 01）；投标、开标、评审、定标的最小单位是标段。
CREATE TABLE IF NOT EXISTS tender_lot (
    id BIGINT NOT NULL AUTO_INCREMENT,
    project_id BIGINT NOT NULL,
    lot_no VARCHAR(20) NOT NULL,
    name VARCHAR(200) NOT NULL,
    max_price_cents BIGINT NOT NULL,
    bid_deadline DATETIME(3) NOT NULL,
    publicity_seconds BIGINT NOT NULL,
    evaluation_rule VARCHAR(40) NOT NULL,
    status VARCHAR(24) NOT NULL,
    published_at DATETIME(3) NULL,
    opened_at DATETIME(3) NULL,
    evaluated_at DATETIME(3) NULL,
    publicity_end_at DATETIME(3) NULL,
    awarded_at DATETIME(3) NULL,
    archived_at DATETIME(3) NULL,
    candidate_bid_id BIGINT NULL,
    candidate_supplier_org_id BIGINT NULL,
    candidate_price_cents BIGINT NULL,
    awarded_bid_id BIGINT NULL,
    awarded_supplier_org_id BIGINT NULL,
    award_price_cents BIGINT NULL,
    failure_reason VARCHAR(255) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_lot_project_no (project_id, lot_no),
    KEY idx_lot_status_deadline (status, bid_deadline),
    CONSTRAINT fk_lot_project FOREIGN KEY (project_id) REFERENCES tender_project (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS bid (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lot_id BIGINT NOT NULL,
    supplier_org_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    current_version INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bid_lot_supplier (lot_id, supplier_org_id),
    CONSTRAINT fk_bid_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id),
    CONSTRAINT fk_bid_supplier FOREIGN KEY (supplier_org_id) REFERENCES organization (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 投标文件正文只以密文形式存在；旧版本永久保留。idempotency_key 由客户端生成，重试必须复用。
CREATE TABLE IF NOT EXISTS bid_revision (
    id BIGINT NOT NULL AUTO_INCREMENT,
    bid_id BIGINT NOT NULL,
    lot_id BIGINT NOT NULL,
    supplier_org_id BIGINT NOT NULL,
    version_no INT NOT NULL,
    idempotency_key VARCHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    wrapped_key VARCHAR(1024) NOT NULL,
    iv VARCHAR(32) NOT NULL,
    key_id VARCHAR(80) NOT NULL,
    ciphertext MEDIUMTEXT NOT NULL,
    ciphertext_sha256 CHAR(64) NOT NULL,
    submitted_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_revision_version (bid_id, version_no),
    UNIQUE KEY uk_revision_idem (supplier_org_id, idempotency_key),
    CONSTRAINT fk_revision_bid FOREIGN KEY (bid_id) REFERENCES bid (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS bid_opening (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lot_id BIGINT NOT NULL,
    bid_id BIGINT NOT NULL,
    revision_no INT NOT NULL,
    supplier_org_id BIGINT NOT NULL,
    outcome VARCHAR(16) NOT NULL,
    price_cents BIGINT NULL,
    payload_json TEXT NULL,
    reason VARCHAR(255) NULL,
    opened_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_opening_lot_bid (lot_id, bid_id),
    CONSTRAINT fk_opening_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id),
    CONSTRAINT fk_opening_bid FOREIGN KEY (bid_id) REFERENCES bid (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS evaluation_result (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lot_id BIGINT NOT NULL,
    bid_id BIGINT NOT NULL,
    supplier_org_id BIGINT NOT NULL,
    outcome VARCHAR(16) NOT NULL,
    price_cents BIGINT NULL,
    reason VARCHAR(255) NULL,
    rank_no INT NULL,
    evaluated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_eval_lot_bid (lot_id, bid_id),
    CONSTRAINT fk_eval_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id),
    CONSTRAINT fk_eval_bid FOREIGN KEY (bid_id) REFERENCES bid (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS archive_record (
    lot_id BIGINT NOT NULL,
    snapshot_json MEDIUMTEXT NOT NULL,
    snapshot_sha256 CHAR(64) NOT NULL,
    audit_head_hash CHAR(64) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (lot_id),
    CONSTRAINT fk_archive_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 全局审计哈希链头。追加审计时锁住这一行，业务事务回滚会连同链头一起回滚。
CREATE TABLE IF NOT EXISTS audit_chain (
    id TINYINT NOT NULL,
    last_seq BIGINT NOT NULL,
    last_hash CHAR(64) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_general_ci;

INSERT IGNORE INTO audit_chain (id, last_seq, last_hash) VALUES (1, 0, REPEAT('0', 64));

CREATE TABLE IF NOT EXISTS audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    seq BIGINT NOT NULL,
    occurred_at DATETIME(3) NOT NULL,
    actor_id BIGINT NULL,
    actor_username VARCHAR(64) NOT NULL,
    action VARCHAR(64) NOT NULL,
    entity_type VARCHAR(32) NOT NULL,
    entity_id BIGINT NOT NULL,
    details_json TEXT NOT NULL,
    prev_hash CHAR(64) NOT NULL,
    entry_hash CHAR(64) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_audit_seq (seq),
    KEY idx_audit_entity (entity_type, entity_id, seq)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
