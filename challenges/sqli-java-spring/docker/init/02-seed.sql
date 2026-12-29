USE range_app;

-- 演示账号（明文密码是故意保留的反面设计；admin 的密码不在文档/页面中公开）
INSERT IGNORE INTO users (id, username, password, display_name, role) VALUES
    (1, 'admin',   'Adm1n@R4nge#2026!', '系统管理员', 'ADMIN'),
    (2, 'analyst', 'analyst123',         '资产分析员', 'ANALYST'),
    (3, 'guest',   'guest123',           '访客',       'GUEST');

-- 资产台账种子数据（中文 UTF-8，验证字符集配置）
INSERT IGNORE INTO assets (id, asset_name, category, owner) VALUES
    (1, '核心业务网关',     '网络设备', '网络运维组'),
    (2, '财务结算服务器',   '服务器',   '财务信息组'),
    (3, '研发测试数据库',   '数据库',   '研发效能组'),
    (4, '办公 VPN 网关',    '安全设备', '信息安全组'),
    (5, '备份存储阵列',     '存储设备', '基础设施组'),
    (6, '日志分析平台',     '安全平台', '安全运营组');
