package com.dropwear.m2.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.dropwear.m2.domain.Shop;

public interface ShopRepository extends JpaRepository<Shop, UUID> {

    boolean existsByDomainIgnoreCase(String domain);

    List<Shop> findByMerchantId(String merchantId);
}
