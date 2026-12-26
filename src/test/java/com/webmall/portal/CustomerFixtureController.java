package com.webmall.portal;
import com.webmall.identity.api.CustomerDtos.CustomerView;
import com.webmall.identity.api.CustomerDtos.RegisterCustomerRequest;
import com.webmall.identity.service.CustomerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;


@RestController
@RequestMapping("/webmall/api/v1/customers")
class CustomerFixtureController {
    private final CustomerService customers;

    CustomerFixtureController(CustomerService customers) { this.customers = customers; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerView register(@Valid @RequestBody RegisterCustomerRequest request) {
        return customers.register(request);
    }

}
