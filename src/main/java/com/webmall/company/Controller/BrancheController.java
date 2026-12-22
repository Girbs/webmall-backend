package com.webmall.company.Controller;

import com.webmall.company.DTO.BrancheReceivingOrders;
import com.webmall.company.Model.Branche;
import com.webmall.company.Repository.BrancheRepository;
import com.webmall.company.Service.BrancheService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Only create, list and the receiving-orders view are implemented; the other endpoints answer an empty 200. */
@RestController
@RequestMapping("/webmall/api/v1/branche")
public class BrancheController {

    private final BrancheRepository branches;
    private final BrancheService brancheService;

    public BrancheController(BrancheRepository branches, BrancheService brancheService) {
        this.branches = branches;
        this.brancheService = brancheService;
    }

    @PostMapping("/new")
    public ResponseEntity<Branche> createBranche(@RequestBody Branche branche) {
        return ResponseEntity.ok(branches.save(branche));
    }

    @GetMapping(value = "/all", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<Branche> getAllBranches() {
        return branches.findAll();
    }

    @GetMapping("/{id}")
    public Branche getBrancheById(@PathVariable Long id) {
        return null;
    }

    @PutMapping("/{id}")
    public ResponseEntity<Branche> updateBranche(@RequestBody Branche branche, @PathVariable Long id) {
        return null;
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<String> deleteBranche(@PathVariable Long id) {
        return null;
    }

    @GetMapping(value = "/receiving-orders/{id-branche}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<BrancheReceivingOrders> getBranchesWithReceivingOrders(@PathVariable("id-branche") Long idBranche) {
        return ResponseEntity.ok(brancheService.getBranchesWithReceivingOrders(idBranche));
    }
}
