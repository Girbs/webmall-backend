package com.webmall.company.IService;

import com.webmall.company.DTO.BrancheReceivingOrders;
import com.webmall.company.Model.Branche;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public interface IBrancheService {
    public List<Branche> findAll();
    public Optional<Branche> findById(Long id);
    public Branche save(Branche branche);
    public Branche update(Long id, Branche branche);
    public void delete(Long id);

    public BrancheReceivingOrders getBranchesWithReceivingOrders(Long brancheId);
}
