package com.webmall.location.web;

import com.webmall.location.api.LocationRequest;
import com.webmall.location.api.LocationStatusRequest;
import com.webmall.location.api.LocationView;
import com.webmall.location.service.LocationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Locations of the authenticated merchant. The merchant comes from the security context, not the URL. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/locations")
public class LocationController {

    private final LocationService service;

    public LocationController(LocationService service) {
        this.service = service;
    }

    @GetMapping
    public List<LocationView> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public LocationView get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LocationView create(@Valid @RequestBody LocationRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    public LocationView update(@PathVariable Long id, @Valid @RequestBody LocationRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/status")
    public LocationView setStatus(@PathVariable Long id, @Valid @RequestBody LocationStatusRequest request) {
        return service.setActive(id, request.active());
    }
}
