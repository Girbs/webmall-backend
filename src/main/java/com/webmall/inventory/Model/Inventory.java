package com.webmall.inventory.Model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

@Entity
@AllArgsConstructor
@NoArgsConstructor
@Data
public class Inventory implements Serializable {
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
}
