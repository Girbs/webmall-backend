package com.webmall.inventory.Model;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.util.Set;

@Entity
@AllArgsConstructor
@NoArgsConstructor
@Setter
@Getter
public class Product implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "idProduct", nullable = false)
    private Long idProduct;
    private String productName;
    private String photo;
    @ManyToOne(fetch = FetchType.LAZY)
    private ProductCategory productCategory;
    @OneToMany(mappedBy = "product", orphanRemoval = true, fetch = FetchType.EAGER)
    private Set<Inventory> inventories;
}
