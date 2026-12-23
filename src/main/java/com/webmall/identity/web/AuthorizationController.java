package com.webmall.identity.web;

import com.webmall.identity.api.AuthorizationDtos.PermissionSetRequest;
import com.webmall.identity.api.AuthorizationDtos.PermissionSetView;
import com.webmall.identity.api.AuthorizationDtos.PermissionView;
import com.webmall.identity.api.AuthorizationDtos.RoleRequest;
import com.webmall.identity.api.AuthorizationDtos.RoleView;
import com.webmall.identity.service.PermissionSetService;
import com.webmall.identity.service.RoleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Roles, custom permission sets and the permission catalogue of the authenticated company. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me")
public class AuthorizationController {

    private final RoleService roles;
    private final PermissionSetService permissionSets;

    public AuthorizationController(RoleService roles, PermissionSetService permissionSets) {
        this.roles = roles;
        this.permissionSets = permissionSets;
    }

    @GetMapping("/roles")
    public List<RoleView> roles() {
        return roles.list();
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    public RoleView createRole(@Valid @RequestBody RoleRequest request) {
        return roles.create(request);
    }

    @PutMapping("/roles/{id}")
    public RoleView updateRole(@PathVariable Long id, @Valid @RequestBody RoleRequest request) {
        return roles.update(id, request);
    }

    @GetMapping("/permission-sets")
    public List<PermissionSetView> permissionSets() {
        return permissionSets.list();
    }

    @PostMapping("/permission-sets")
    @ResponseStatus(HttpStatus.CREATED)
    public PermissionSetView createPermissionSet(@Valid @RequestBody PermissionSetRequest request) {
        return permissionSets.create(request);
    }

    @PutMapping("/permission-sets/{id}")
    public PermissionSetView updatePermissionSet(@PathVariable Long id, @Valid @RequestBody PermissionSetRequest request) {
        return permissionSets.update(id, request);
    }

    @GetMapping("/permissions")
    public List<PermissionView> permissions() {
        return permissionSets.catalogue();
    }
}
