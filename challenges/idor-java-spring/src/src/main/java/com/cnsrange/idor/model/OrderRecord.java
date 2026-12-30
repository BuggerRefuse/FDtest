package com.cnsrange.idor.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 数据库中的订单行。{@code remark} 是订单私有备注，只在详情接口中返回。
 */
public record OrderRecord(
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
