package com.orderflow.orderflow_api;

import com.orderflow.entity.Order;
import com.orderflow.entity.OrderStatus;
import com.orderflow.repository.OrderRepository;
import com.orderflow.service.OrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @InjectMocks
    private OrderService orderService;

    @Test
    void createOrder_calculatesTotalAndSetsPendingStatus() {
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.createOrder("Nguyen Van A", "Laptop", 2, new BigDecimal("1500.00"));

        assertThat(result.getTotalPrice()).isEqualByComparingTo("3000.00");
        assertThat(result.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void createOrder_rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> orderService.createOrder("A", "Mouse", 0, new BigDecimal("10.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
