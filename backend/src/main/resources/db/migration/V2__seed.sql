-- 演示账号：demo / demo123（BCrypt cost 10）；请按题目任务书替换/补充种子账号。
INSERT INTO sys_user (id, username, password_hash, display_name, roles, tenant_id, enabled)
VALUES (1, 'demo', '$2a$10$6njofn/88mUeYM8W8EBkE.d3ib.f65g7IPCGO43YIOMnhOmvYvzfa', '演示账号', 'ADMIN,USER', NULL, 1);
