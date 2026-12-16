package com.webmall.company.Service;

import com.webmall.company.DTO.BrancheReceivingOrders;
import com.webmall.company.DTO.ReceivingOrderDTO;
import com.webmall.company.IService.IBrancheService;
import com.webmall.company.Model.Branche;
import com.webmall.company.Repository.BrancheRepository;
import com.webmall.inventory.IService.IReceivingOrderService;
import com.webmall.inventory.Model.ReceivingOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
@Service
public class BrancheService implements IBrancheService {
    @Autowired
    BrancheRepository brancheRepository;

    @Autowired
    IReceivingOrderService receivingOrderService;
    @Override
    public List<Branche> findAll() {
        return brancheRepository.findAll();
    }

    @Override
    public Optional<Branche> findById(Long id) {
        return Optional.empty();
    }

    @Override
    public Branche save(Branche branche) {
        return brancheRepository.save(branche);
    }

    @Override
    public Branche update(Long id, Branche branche) {
        return null;
    }

    @Override
    public void delete(Long id) {
    }

    @Override
    public BrancheReceivingOrders getBranchesWithReceivingOrders(Long brancheId) {
        var branche = brancheRepository.findById(brancheId)
                .orElse(Branche.builder().idBranche(brancheId).brancheName("No Branche").build());
        var receivingOrders = receivingOrderService.getAllReceivingOrderByBranche(brancheId).stream()
                .map(this::toReceivingOrderDTO)
                .toList();
        return BrancheReceivingOrders.builder()
                .idBranche(branche.getIdBranche())
                .brancheName(branche.getBrancheName())
                .branchAdress(branche.getBranchAdress())
                .brancheTelephone(branche.getBrancheTelephone())
                .country(branche.getCountry())
                .receivingOrderList(receivingOrders)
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
