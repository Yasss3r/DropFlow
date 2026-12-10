package com.dropwear.m2.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.dropwear.m2.domain.ImportedOrder;

public interface ImportedOrderRepository extends JpaRepository<ImportedOrder, UUID> {
}
