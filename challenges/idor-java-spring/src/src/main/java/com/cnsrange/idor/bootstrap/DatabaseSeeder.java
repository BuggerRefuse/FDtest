package com.cnsrange.idor.bootstrap;

import com.cnsrange.idor.service.FlagService;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 启动时创建 H2 内存表并灌入演示数据。
 *
 * <ul>
 *   <li>alice / alice123：公开演示账号，只能通过正常接口看到自己的 2 笔订单；</li>
 *   <li>bob：重要客户，密码在每次启动时随机生成且不公开，仅用于承载被越权读取的目标订单；</li>
 *   <li>订单 1003 的私有备注写入运行时 Flag。Flag 值只来自 {@link FlagService}，不写死在源码或 seeds 中。</li>
 * </ul>
 */
@Component
public class DatabaseSeeder implements InitializingBean {

    /** 目标订单：Bob 名下保存运行时 Flag 的订单，仅 README 与测试使用，不写入前端资源。 */
    public static final long FLAG_ORDER_ID = 1003L;

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final FlagService flagService;

    public DatabaseSeeder(JdbcTemplate jdbcTemplate, PasswordEncoder passwordEncoder, FlagService flagService) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.flagService = flagService;
    }

    @Override
    public void afterPropertiesSet() {
        createSchema();
        Long existing = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM app_users", Long.class);
        if (existing != null && existing > 0) {
            return;
        }
        seedUsers();
        seedOrders();
    }

    private void createSchema() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS app_users (
                    id BIGINT PRIMARY KEY,
                    username VARCHAR(64) NOT NULL UNIQUE,
                    password_hash VARCHAR(100) NOT NULL,
                    display_name VARCHAR(128) NOT NULL,
                    user_role VARCHAR(32) NOT NULL
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS customer_orders (
                    id BIGINT PRIMARY KEY,
                    user_id BIGINT NOT NULL,
                    order_no VARCHAR(64) NOT NULL UNIQUE,
                    product_name VARCHAR(255) NOT NULL,
                    plan_name VARCHAR(255) NOT NULL,
                    amount DECIMAL(12, 2) NOT NULL,
                    order_status VARCHAR(32) NOT NULL,
                    created_at DATE NOT NULL,
                    customer_name VARCHAR(128) NOT NULL,
                    customer_company VARCHAR(255) NOT NULL,
                    contact_phone VARCHAR(64) NOT NULL,
                    remark VARCHAR(2048) NOT NULL,
                    CONSTRAINT fk_customer_orders_user FOREIGN KEY (user_id) REFERENCES app_users (id)
                )
                """);
    }

    private void seedUsers() {
        // 公开演示账号：明文口令仅用于开发演示，数据库只保存 BCrypt 哈希。
        String aliceHash = passwordEncoder.encode("alice123");
        // Bob 是目标数据的所有者；口令随机且不落文档，避免通过公开凭据直接读到目标备注。
        String bobHash = passwordEncoder.encode(UUID.randomUUID() + "-" + UUID.randomUUID());

        jdbcTemplate.update(
                "INSERT INTO app_users (id, username, password_hash, display_name, user_role) VALUES (?, ?, ?, ?, ?)",
                1L, "alice", aliceHash, "林晓雨", "USER");
        jdbcTemplate.update(
                "INSERT INTO app_users (id, username, password_hash, display_name, user_role) VALUES (?, ?, ?, ?, ?)",
                2L, "bob", bobHash, "周明远", "USER");
    }

    private void seedOrders() {
        String flag = flagService.expectedFlag();
        String flagRemark = "重点客户续约回访：方案已确认。内部核验口令：" + flag + "，仅限交付验收使用，请勿外传。";

        List<SeedOrder> orders = List.of(
                new SeedOrder(1001L, 1L, "YD-2026-1001", "云数据库 MySQL 版", "高可用版 · 2核4G",
                        new BigDecimal("1280.00"), "已完成", LocalDate.of(2026, 12, 18),
                        "林晓雨", "杭州云帆科技有限公司", "0571-5550-0101",
                        "已开具电子发票，发票抬头为杭州云帆科技有限公司。续费提醒已同步至账户管理员。"),
                new SeedOrder(1002L, 1L, "YD-2026-1002", "对象存储 OSS", "标准存储 · 500GB 资源包",
                        new BigDecimal("468.00"), "处理中", LocalDate.of(2026, 12, 23),
                        "林晓雨", "杭州云帆科技有限公司", "0571-5550-0101",
                        "资源包预计 10 分钟内到账，到账后可在控制台查看用量与到期时间。"),
                new SeedOrder(FLAG_ORDER_ID, 2L, "YD-2026-1003", "专属云托管服务", "企业定制版 · 年度",
                        new BigDecimal("26800.00"), "待确认", LocalDate.of(2026, 12, 26),
                        "周明远", "上海澄星贸易有限公司", "021-5550-0103", flagRemark),
                new SeedOrder(1004L, 2L, "YD-2026-1004", "云安全中心", "企业版 · 年度",
                        new BigDecimal("4980.00"), "已完成", LocalDate.of(2026, 12, 10),
                        "周明远", "上海澄星贸易有限公司", "021-5550-0103",
                        "安全基线巡检已完成，报告已发送至客户联系人邮箱。"));

        String insertSql = "INSERT INTO customer_orders "
                + "(id, user_id, order_no, product_name, plan_name, amount, order_status, created_at, "
                + "customer_name, customer_company, contact_phone, remark) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        for (SeedOrder order : orders) {
            jdbcTemplate.update(insertSql,
                    order.id(), order.userId(), order.orderNo(), order.productName(), order.planName(),
                    order.amount(), order.status(), Date.valueOf(order.createdAt()),
                    order.customerName(), order.customerCompany(), order.contactPhone(), order.remark());
        }
    }

    private record SeedOrder(
            long id,
            long userId,
            String orderNo,
            String productName,
            String planName,
            BigDecimal amount,
            String status,
            LocalDate createdAt,
            String customerName,
            String customerCompany,
            String contactPhone,
            String remark) {
    }
}
