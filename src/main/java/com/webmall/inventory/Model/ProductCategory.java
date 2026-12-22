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
public class ProductCategory implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "idProductCategory", nullable = false)
    private Long idProductCategory;

    private String categoryName;
    private String description;
    @OneToMany(mappedBy = "productCategory", orphanRemoval = true, fetch = FetchType.EAGER)
    private Set<Product> products;
}
