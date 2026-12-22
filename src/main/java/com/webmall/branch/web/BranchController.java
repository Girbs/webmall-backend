package com.webmall.branch.web;

import com.webmall.branch.api.BranchRequest;
import com.webmall.branch.api.BranchStatusRequest;
import com.webmall.branch.api.BranchView;
import com.webmall.branch.service.BranchService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Branches of the authenticated company. The company comes from the security context, not the URL. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/branches")
public class BranchController {

    private final BranchService service;

    public BranchController(BranchService service) {
        this.service = service;
    }

    @GetMapping
    public List<BranchView> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public BranchView get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BranchView create(@Valid @RequestBody BranchRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    public BranchView update(@PathVariable Long id, @Valid @RequestBody BranchRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/status")
    public BranchView setStatus(@PathVariable Long id, @Valid @RequestBody BranchStatusRequest request) {
        return service.setActive(id, request.active());
    }
}
