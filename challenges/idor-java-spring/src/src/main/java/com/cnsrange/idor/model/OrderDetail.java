package com.cnsrange.idor.model;

import java.math.BigDecimal;

/**
 * 订单详情 DTO，包含私有备注 {@code remark}。本场景中装载 Flag 的备注即通过该字段暴露。
 */
public record OrderDetail(
        long id,
        String orderNo,
        String productName,
        String planName,
        BigDecimal amount,
        String status,
        String createdAt,
        String customerName,
        String customerCompany,
        String contactPhone,
        String remark) {

    public static OrderDetail from(OrderRecord order) {
        return new OrderDetail(
                order.id(),
                order.orderNo(),
                order.productName(),
                order.planName(),
                order.amount(),
                order.status(),
                order.createdAt().toString(),
                order.customerName(),
                order.customerCompany(),
                order.contactPhone(),
                order.remark());
    }
}
