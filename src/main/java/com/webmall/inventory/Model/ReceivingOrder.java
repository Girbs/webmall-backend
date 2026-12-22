package com.webmall.inventory.Model;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.time.Instant;
import java.util.Collection;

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
    private String description;
    private Instant receivedDate;
    private Instant postedDate;
    private String status;
    @OneToMany(mappedBy = "receivingOrder")
    private Collection<Inventory> inventory;
    private Long idBranche;
}
