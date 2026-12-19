-- jiaoyi-ai-build 第二阶段结构（MySQL 5.7+ / 8.0，InnoDB，UTC 时间）
-- 只新增表，不修改 V001 的列；本脚本幂等，发布时由 DBA 在 V001 之后执行。

-- 标段扩展：投标担保金额与专家面板。旧标段没有扩展行时按担保 0、无专家面板处理。
CREATE TABLE IF NOT EXISTS lot_extension (
    lot_id BIGINT NOT NULL,
    bid_bond_cents BIGINT NOT NULL DEFAULT 0,
    expert_reviewer_user_id BIGINT NULL,
    expert_scorer_ids VARCHAR(200) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (lot_id),
    CONSTRAINT fk_lot_extension_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id),
    CONSTRAINT fk_lot_extension_reviewer FOREIGN KEY (expert_reviewer_user_id) REFERENCES sys_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 专家评审轮次。active_guard 由数据库保证每标段至多一个 PENDING/READY 活动轮次。
CREATE TABLE IF NOT EXISTS expert_review (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lot_id BIGINT NOT NULL,
    round_no INT NOT NULL,
    status VARCHAR(16) NOT NULL,
    return_reason VARCHAR(500) NULL,
    reviewed_by BIGINT NULL,
    reviewed_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    active_guard TINYINT GENERATED ALWAYS AS (
        CASE WHEN status IN ('PENDING', 'READY') THEN 1 ELSE NULL END
    ) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uk_expert_review_round (lot_id, round_no),
    UNIQUE KEY uk_expert_review_active (lot_id, active_guard),
    CONSTRAINT fk_expert_review_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id),
    CONSTRAINT fk_expert_review_user FOREIGN KEY (reviewed_by) REFERENCES sys_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 专家评分：同一轮同一专家对同一投标只能提交一次。
CREATE TABLE IF NOT EXISTS expert_score (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lot_id BIGINT NOT NULL,
    round_no INT NOT NULL,
    expert_user_id BIGINT NOT NULL,
    bid_id BIGINT NOT NULL,
    score INT NOT NULL,
    submitted_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_expert_score_item (lot_id, round_no, expert_user_id, bid_id),
    KEY idx_expert_score_lot_round (lot_id, round_no),
    CONSTRAINT fk_expert_score_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id),
    CONSTRAINT fk_expert_score_user FOREIGN KEY (expert_user_id) REFERENCES sys_user (id),
    CONSTRAINT fk_expert_score_bid FOREIGN KEY (bid_id) REFERENCES bid (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 公告：每标段每种类型只生成一条时点快照。
CREATE TABLE IF NOT EXISTS announcement (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lot_id BIGINT NOT NULL,
    announcement_type VARCHAR(32) NOT NULL,
    title VARCHAR(255) NOT NULL,
    content TEXT NOT NULL,
    published_at DATETIME(3) NOT NULL,
    period_end_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_announcement_lot_type (lot_id, announcement_type),
    CONSTRAINT fk_announcement_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 异议与投诉：同一表保存，处理角色由 case_type 决定。
CREATE TABLE IF NOT EXISTS objection_case (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lot_id BIGINT NOT NULL,
    supplier_org_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    case_type VARCHAR(16) NOT NULL,
    title VARCHAR(200) NOT NULL,
    content TEXT NOT NULL,
    status VARCHAR(16) NOT NULL,
    decision_note VARCHAR(1000) NULL,
    decided_by BIGINT NULL,
    decided_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_objection_lot_status (lot_id, status),
    CONSTRAINT fk_objection_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id),
    CONSTRAINT fk_objection_supplier FOREIGN KEY (supplier_org_id) REFERENCES organization (id),
    CONSTRAINT fk_objection_creator FOREIGN KEY (created_by) REFERENCES sys_user (id),
    CONSTRAINT fk_objection_decider FOREIGN KEY (decided_by) REFERENCES sys_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 投标担保：每标段每供应商只有一笔，金额由标段要求决定。
CREATE TABLE IF NOT EXISTS finance_bond (
    id BIGINT NOT NULL AUTO_INCREMENT,
    bond_no VARCHAR(40) NOT NULL,
    lot_id BIGINT NOT NULL,
    supplier_org_id BIGINT NOT NULL,
    bond_type VARCHAR(16) NOT NULL,
    amount_cents BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL,
    channel VARCHAR(16) NOT NULL,
    valid_until DATETIME(3) NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    activated_at DATETIME(3) NULL,
    closed_at DATETIME(3) NULL,
    settlement_reason VARCHAR(255) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_finance_bond_no (bond_no),
    UNIQUE KEY uk_finance_bond_lot_supplier (lot_id, supplier_org_id),
    CONSTRAINT fk_finance_bond_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id),
    CONSTRAINT fk_finance_bond_supplier FOREIGN KEY (supplier_org_id) REFERENCES organization (id),
    CONSTRAINT fk_finance_bond_creator FOREIGN KEY (created_by) REFERENCES sys_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 担保订单：激活、退款、解除、没收。pending_guard 保证每担保至多一笔 PENDING 订单。
CREATE TABLE IF NOT EXISTS finance_order (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_no VARCHAR(40) NOT NULL,
    bond_id BIGINT NOT NULL,
    purpose VARCHAR(16) NOT NULL,
    channel VARCHAR(16) NOT NULL,
    amount_cents BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    completed_at DATETIME(3) NULL,
    external_trade_no VARCHAR(80) NULL,
    failure_reason VARCHAR(255) NULL,
    pending_guard TINYINT GENERATED ALWAYS AS (
        CASE WHEN status = 'PENDING' THEN 1 ELSE NULL END
    ) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uk_finance_order_no (order_no),
    UNIQUE KEY uk_finance_order_pending (bond_id, pending_guard),
    KEY idx_finance_order_channel_created (channel, created_at),
    CONSTRAINT fk_finance_order_bond FOREIGN KEY (bond_id) REFERENCES finance_bond (id),
    CONSTRAINT fk_finance_order_creator FOREIGN KEY (created_by) REFERENCES sys_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 已验签回调事件：保存首次响应，用于原文一致重放返回原状态码与响应体。
CREATE TABLE IF NOT EXISTS finance_callback (
    id BIGINT NOT NULL AUTO_INCREMENT,
    channel VARCHAR(16) NOT NULL,
    event_id VARCHAR(100) NOT NULL,
    body_sha256 CHAR(64) NOT NULL,
    event_type VARCHAR(32) NULL,
    order_no VARCHAR(40) NULL,
    outcome VARCHAR(16) NOT NULL,
    response_status INT NOT NULL,
    response_body TEXT NOT NULL,
    processed_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_finance_callback_event (channel, event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 对账批次：保存监管提交的时点快照和逐笔差异 JSON。
CREATE TABLE IF NOT EXISTS reconciliation_batch (
    id BIGINT NOT NULL AUTO_INCREMENT,
    channel VARCHAR(16) NOT NULL,
    as_of DATETIME(3) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    total_internal INT NOT NULL,
    total_external INT NOT NULL,
    matched_count INT NOT NULL,
    diff_count INT NOT NULL,
    items_json MEDIUMTEXT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_reconciliation_creator FOREIGN KEY (created_by) REFERENCES sys_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
