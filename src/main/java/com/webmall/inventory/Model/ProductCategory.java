/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package com.webmall.inventory.Model;

import java.io.Serializable;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonManagedReference;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CascadeType;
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
public class ProductCategory implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "idProductCategory", nullable = false)
    private Long idProductCategory;

    private String categoryName;
    private String description;
    @OneToMany(mappedBy = "productCategory", orphanRemoval = true,fetch = FetchType.EAGER )
    private Set<Product> products ;
}
