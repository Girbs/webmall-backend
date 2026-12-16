/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package com.webmall.inventory.Model;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonBackReference;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.transaction.annotation.Transactional;

/**
 *
 * @author mac
 */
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
    @OneToMany(mappedBy = "product", orphanRemoval = true,fetch = FetchType.EAGER )
    private Set<Inventory> inventories ;
}
