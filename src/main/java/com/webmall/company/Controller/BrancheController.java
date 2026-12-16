package com.webmall.company.Controller;

import com.webmall.company.DTO.BrancheReceivingOrders;
import com.webmall.company.IController.IBrancheController;
import com.webmall.company.Model.Branche;
import com.webmall.company.Service.BrancheService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class BrancheController implements IBrancheController {
    @Autowired
    BrancheService brancheService;
    @Override
    public ResponseEntity<Branche> createBranche(Branche branche) {
        Branche br = brancheService.save(branche);
        return ResponseEntity.ok(br);
    }

    @Override
    public List<Branche> getAllBranches() {
        return brancheService.findAll();
    }

    @Override
    public Branche getBrancheById(Long id) {
        return null;
    }

    @Override
    public ResponseEntity<Branche> UpdateBranche(Branche branche, Long id) {
        return null;
    }

    @Override
    public ResponseEntity<String> deleteBranche(Long id) {
        return null;
    }

    @Override
    public ResponseEntity<BrancheReceivingOrders> getBranchesWithReceivingOrders(Long idBranche) {

        return ResponseEntity.ok(brancheService.getBranchesWithReceivingOrders(idBranche));
    }
}
