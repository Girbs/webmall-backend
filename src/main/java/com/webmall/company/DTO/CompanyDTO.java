package com.webmall.company.DTO;

import lombok.Data;

@Data
public class CompanyDTO {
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
}
