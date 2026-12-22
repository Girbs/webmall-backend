package com.webmall.company.Service;

import com.webmall.company.DTO.BrancheReceivingOrders;
import com.webmall.company.DTO.ReceivingOrderDTO;
import com.webmall.company.Model.Branche;
import com.webmall.company.Repository.BrancheRepository;
import com.webmall.inventory.Model.ReceivingOrder;
import com.webmall.inventory.Repository.ReceivingOrderRepository;
import org.springframework.stereotype.Service;

@Service
public class BrancheService {

    private final BrancheRepository branches;
    private final ReceivingOrderRepository receivingOrders;

    public BrancheService(BrancheRepository branches, ReceivingOrderRepository receivingOrders) {
        this.branches = branches;
        this.receivingOrders = receivingOrders;
    }

    public BrancheReceivingOrders getBranchesWithReceivingOrders(Long brancheId) {
        var branche = branches.findById(brancheId)
                .orElse(Branche.builder().idBranche(brancheId).brancheName("No Branche").build());
        var orders = receivingOrders.findAllByIdBranche(brancheId).stream()
                .map(this::toReceivingOrderDTO)
                .toList();
        return BrancheReceivingOrders.builder()
                .idBranche(branche.getIdBranche())
                .brancheName(branche.getBrancheName())
                .branchAdress(branche.getBranchAdress())
                .brancheTelephone(branche.getBrancheTelephone())
                .country(branche.getCountry())
                .receivingOrderList(orders)
                .build();
    }

    private ReceivingOrderDTO toReceivingOrderDTO(ReceivingOrder receivingOrder) {
        return ReceivingOrderDTO.builder()
                .idReceivingOrder(receivingOrder.getIdReceivingOrder())
                .description(receivingOrder.getDescription())
                .receivedDate(receivingOrder.getReceivedDate())
                .postedDate(receivingOrder.getPostedDate())
                .status(receivingOrder.getStatus())
                .brancheId(receivingOrder.getIdBranche())
                .build();
    }
}
