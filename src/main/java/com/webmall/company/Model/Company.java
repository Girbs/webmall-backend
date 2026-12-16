package com.webmall.company.Model;


import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Collection;
import java.util.Date;

@Entity
@AllArgsConstructor
@NoArgsConstructor
@Data
public class Company implements Serializable {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long idCompany;
    private String companyName;
    private String companyAddress;
    private String companyPhone1;
    private String companyPhone2;
    private String companyWebsite;
    private Integer userLicences;
    private Integer licencesUsed;
    private Integer remainingLisence;
    private String typeOfLicence;
    private Boolean isActive;
    private Long primaryContact;
    private Boolean onlineSeller;
    private String accountNumber;
    private String salesforceId;
    private Boolean isDeleted;
    private Date expirationDate;


   @OneToMany(mappedBy = "company", fetch = FetchType.EAGER)
   private Collection<Branche> branches;

}