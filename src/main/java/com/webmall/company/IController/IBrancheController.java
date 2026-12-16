package com.webmall.company.IController;

import com.webmall.company.DTO.BrancheReceivingOrders;
import com.webmall.company.Model.Branche;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
@RequestMapping("/webmall/api/v1/branche")
public interface IBrancheController {
    @PostMapping("/new")
    public ResponseEntity<Branche> createBranche(@RequestBody Branche branche);
    @GetMapping(value = "/all", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<Branche> getAllBranches();
    @GetMapping("/{id}")
    public Branche getBrancheById(@PathVariable(name="id") Long id);
    @PutMapping("/{id}")
    public  ResponseEntity<Branche> UpdateBranche(@RequestBody Branche branche, @PathVariable(name = "id") Long id);
    @DeleteMapping("/{id}")
    ResponseEntity<String> deleteBranche(@PathVariable (name="id") Long id);

    @GetMapping(value = "/receiving-orders/{id-branche}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<BrancheReceivingOrders> getBranchesWithReceivingOrders(@PathVariable("id-branche") Long idBranche );
}
