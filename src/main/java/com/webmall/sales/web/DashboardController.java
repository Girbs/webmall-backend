package com.webmall.sales.web;

import com.webmall.sales.service.DashboardService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/webmall/api/v1/merchants/me/dashboard")
public class DashboardController {
    private final DashboardService service;

    public DashboardController(DashboardService service) {
        this.service = service;
    }

    @GetMapping
    public DashboardService.Dashboard dashboard(@RequestParam(required = false) Long branchId,
                                                @RequestParam(defaultValue = "week") String period) {
        return service.dashboard(branchId, period);
    }
}
