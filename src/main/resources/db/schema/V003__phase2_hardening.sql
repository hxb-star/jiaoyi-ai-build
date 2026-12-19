-- 第二阶段加固：回调事件 ID 使用二进制排序规则，区分大小写，避免 utf8mb4_unicode_ci 将不同事件误合并。
-- 可重复执行；发布时由 DBA 在 V002 之后执行。
ALTER TABLE finance_callback
    MODIFY COLUMN event_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL;
