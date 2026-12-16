/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package com.webmall.inventory.Model;

import java.io.Serializable;
import java.time.Instant;
import java.util.Collection;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 *
 * @author mac
 */
@Entity
@AllArgsConstructor
@NoArgsConstructor
@Data
public class Inventory implements Serializable{
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long idInventory;
    private double quantity;
    private double unitCost;
    private Instant expirationDate;
    private Boolean sellOnline;
    
    @ManyToOne
    private ReceivingOrder receivingOrder;
    @ManyToOne
    private Product product;
//    @OneToMany(mappedBy="inventory")
//    private Collection <OrderLineItem> orderLineItem;

    
}
