package com.webmall.company.DTO;

import lombok.Builder;
import lombok.Data;

import java.util.List;
@Data
@Builder
public class BrancheReceivingOrders {
    private long idBranche;
    private String brancheName;
    private String branchAdress;
    private String brancheTelephone;
    private String country;
    List<ReceivingOrderDTO> receivingOrderList;
}
