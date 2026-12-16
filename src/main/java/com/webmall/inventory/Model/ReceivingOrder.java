/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package com.webmall.inventory.Model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.time.Instant;
import java.util.Collection;

import jakarta.persistence.*;
import lombok.*;

/**
 *
 * @author mac
 */
@Entity
@AllArgsConstructor
@NoArgsConstructor
@Setter
@Getter
public class ReceivingOrder implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "idReceivingOrder", nullable = false)
    private Long idReceivingOrder;

    //    @Id
//    @GeneratedValue(strategy = GenerationType.IDENTITY)
//    private Long idLot;
    private String description;
    private Instant receivedDate;
    private Instant postedDate;
    private String status;
    @OneToMany(mappedBy = "receivingOrder")
    private Collection <Inventory> inventory;
    private Long idBranche ;
}
