package com.cnsrange.idor.controller;

import com.cnsrange.idor.model.LoginUser;
import com.cnsrange.idor.model.OrderDetail;
import com.cnsrange.idor.model.OrderRecord;
import com.cnsrange.idor.model.OrderSummary;
import com.cnsrange.idor.repository.OrderRepository;
import com.cnsrange.idor.service.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订单接口。
 *
 * <p>【故意保留的漏洞】{@code GET /api/orders/{id}} 只校验“已登录”，不校验订单是否属于当前用户，
 * 属于典型的越权访问 / IDOR（OWASP A01:2025，CWE-639）。订单列表接口按当前会话用户过滤，
 * 详情接口则直接按主键查询并返回；已登录用户只要修改路径中的编号即可读取他人的订单与备注。</p>
 *
 * <p>所有 SQL 均通过 JDBC {@code ?} 占位符绑定，本场景不存在 SQL 注入。</p>
 */
@RestController
@RequestMapping("/api")
public class OrderController {

    private final OrderRepository orderRepository;
    private final SessionService sessionService;

    public OrderController(OrderRepository orderRepository, SessionService sessionService) {
        this.orderRepository = orderRepository;
        this.sessionService = sessionService;
    }

    /** 当前登录用户自己的订单列表；响应不含订单备注，避免列表直接泄露私有字段。 */
    @GetMapping("/orders")
    public ResponseEntity<?> list(HttpServletRequest request) {
        LoginUser user = sessionService.currentUser(request);
        if (user == null) {
            return unauthorized();
        }
        List<OrderSummary> orders = orderRepository.findByUserId(user.id()).stream()
                .map(OrderSummary::from)
                .toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("count", orders.size());
        body.put("orders", orders);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    /**
     * 订单详情（漏洞点）。
     *
     * <p>这里故意只做登录校验，缺少 {@code order.userId() == currentUser.id()}（或等价的归属/角色）
     * 校验，因此 Alice 的会话可以读取 Bob 的订单 1003。修复方式见 README「修复对照」。</p>
     */
    @GetMapping("/orders/{id}")
    public ResponseEntity<?> detail(@PathVariable("id") String rawId, HttpServletRequest request) {
        LoginUser currentUser = sessionService.currentUser(request);
        if (currentUser == null) {
            return unauthorized();
        }

        long orderId;
        try {
            orderId = Long.parseLong(rawId);
        } catch (NumberFormatException ex) {
            return error(HttpStatus.BAD_REQUEST, "订单编号格式不正确");
        }
        if (orderId <= 0) {
            return error(HttpStatus.BAD_REQUEST, "订单编号格式不正确");
        }

        Optional<OrderRecord> found = orderRepository.findById(orderId);
        if (found.isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "订单不存在");
        }

        // ===== 故意不安全：只校验已登录，未校验 found.get().userId() 是否等于 currentUser.id() =====
        OrderDetail detail = OrderDetail.from(found.get());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(detail);
    }

    private static ResponseEntity<Map<String, Object>> unauthorized() {
        return error(HttpStatus.UNAUTHORIZED, "未登录或会话已过期");
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(Map.of("error", message));
    }
}
