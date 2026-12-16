package com.webmall.company.Model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Entity
@AllArgsConstructor
@NoArgsConstructor
@Data
@Builder
public class Branche implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private long idBranche;
    private String brancheName;
    private String branchAdress;
    private String brancheTelephone;
    private String country;

    @ManyToOne(cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    private Company company;
}