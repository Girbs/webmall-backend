package com.webmall.inventory.Repository;

import com.webmall.inventory.Model.Product;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository extends JpaRepository<Product, Long> {
}
