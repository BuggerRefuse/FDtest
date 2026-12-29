package com.cnsrange.idor.repository;

import com.cnsrange.idor.model.OrderRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 订单数据访问层。所有用户输入都通过 JDBC {@code ?} 占位符绑定，SQL 文本只由常量拼接。
 *
 * <p>{@link #findById(long)} 只按主键查询，本身不包含归属过滤；
 * 是否允许当前会话读取该订单应在业务/控制器层判断。本场景故意漏掉了该判断（见 OrderController）。</p>
 */
@Repository
public class OrderRepository {

    private static final String COLUMNS =
            "id, user_id, order_no, product_name, plan_name, amount, order_status, created_at, "
                    + "customer_name, customer_company, contact_phone, remark";

    private final JdbcTemplate jdbcTemplate;

    public OrderRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 只返回指定用户自己的订单，供订单列表接口使用。 */
    public List<OrderRecord> findByUserId(long userId) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM customer_orders "
                        + "WHERE user_id = ? ORDER BY created_at DESC, id DESC",
                this::mapRow,
                userId);
    }

    /** 按订单编号查询详情；不限定 user_id，归属校验由调用方负责。 */
    public Optional<OrderRecord> findById(long orderId) {
        List<OrderRecord> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM customer_orders WHERE id = ?",
                this::mapRow,
                orderId);
        return rows.stream().findFirst();
    }

    private OrderRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new OrderRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("order_no"),
                rs.getString("product_name"),
                rs.getString("plan_name"),
                rs.getBigDecimal("amount"),
                rs.getString("order_status"),
                rs.getObject("created_at", LocalDate.class),
                rs.getString("customer_name"),
                rs.getString("customer_company"),
                rs.getString("contact_phone"),
                rs.getString("remark"));
    }
}
