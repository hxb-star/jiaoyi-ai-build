-- 第三阶段（演示级）附件元数据表：文件内容只保存在 MinIO，本表不保存文件字节。
-- MySQL 5.7+/8.0；只新增表，可重复执行。

CREATE TABLE IF NOT EXISTS attachment (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lot_id BIGINT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    owner_org_id BIGINT NOT NULL,
    uploaded_by BIGINT NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes BIGINT NOT NULL,
    sha256 CHAR(64) NOT NULL,
    object_key VARCHAR(512) NOT NULL,
    status VARCHAR(16) NOT NULL,
    bid_revision_id BIGINT NULL,
    file_key VARCHAR(64) NULL,
    file_iv VARCHAR(32) NULL,
    created_at DATETIME(3) NOT NULL,
    completed_at DATETIME(3) NULL,
    opened_at DATETIME(3) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_attachment_object_key (object_key),
    UNIQUE KEY uk_attachment_bid_revision (bid_revision_id),
    KEY idx_attachment_lot_kind_status (lot_id, kind, status),
    CONSTRAINT fk_attachment_lot FOREIGN KEY (lot_id) REFERENCES tender_lot (id),
    CONSTRAINT fk_attachment_owner_org FOREIGN KEY (owner_org_id) REFERENCES organization (id),
    CONSTRAINT fk_attachment_uploader FOREIGN KEY (uploaded_by) REFERENCES sys_user (id),
    CONSTRAINT fk_attachment_bid_revision FOREIGN KEY (bid_revision_id) REFERENCES bid_revision (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
