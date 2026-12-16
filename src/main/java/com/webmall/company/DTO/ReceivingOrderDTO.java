package com.webmall.company.DTO;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;

@Data
@Builder
public class ReceivingOrderDTO {
    private Long idReceivingOrder;
    private String description;
    private Instant receivedDate;
    private Instant postedDate;
    private String status;
    private Long brancheId ;
}
