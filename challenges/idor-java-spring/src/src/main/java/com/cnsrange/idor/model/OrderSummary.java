package com.cnsrange.idor.model;

import java.math.BigDecimal;

/**
 * 订单列表项：刻意不包含私有备注、客户联系信息等敏感详情。
 */
public record OrderSummary(
        long id,
        String orderNo,
        String productName,
        String planName,
        BigDecimal amount,
        String status,
        String createdAt) {

    public static OrderSummary from(OrderRecord order) {
        return new OrderSummary(
                order.id(),
                order.orderNo(),
                order.productName(),
                order.planName(),
                order.amount(),
                order.status(),
                order.createdAt().toString());
    }
}
