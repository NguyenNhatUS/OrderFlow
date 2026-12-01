package com.orderflow.orderflow_api.repository;

import com.orderflow.orderflow_api.entity.Order;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<Order, Long> {
}
