package com.orderflow.controller;

import com.orderflow.entity.Order;
import com.orderflow.entity.OrderStatus;
import com.orderflow.service.OrderService;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    public record CreateOrderRequest(
            @NotBlank String customerName,
            @NotBlank String productName,
            @NotNull @Min(1) Integer quantity,
            @NotNull @DecimalMin("0.01") BigDecimal unitPrice
    ) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Order create(@RequestBody @jakarta.validation.Valid CreateOrderRequest req) {
        return orderService.createOrder(req.customerName(), req.productName(), req.quantity(), req.unitPrice());
    }

    @GetMapping
    public List<Order> list() {
        return orderService.getAllOrders();
    }

    @PatchMapping("/{id}/status")
    public Order updateStatus(@PathVariable Long id, @RequestParam OrderStatus status) {
        return orderService.updateStatus(id, status);
    }
}
