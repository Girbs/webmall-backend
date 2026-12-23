package com.webmall.identity.web;

import com.webmall.identity.api.CustomerDtos.AddressRequest;
import com.webmall.identity.api.CustomerDtos.AddressView;
import com.webmall.identity.api.CustomerDtos.CustomerView;
import com.webmall.identity.api.CustomerDtos.RegisterCustomerRequest;
import com.webmall.identity.api.CustomerDtos.UpdateCustomerRequest;
import com.webmall.identity.service.CustomerAddressService;
import com.webmall.identity.service.CustomerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The customer side of the platform. Registration is public; everything under /me is the signed-in customer's own. */
@RestController
@RequestMapping("/webmall/api/v1/customers")
public class CustomerController {

    private final CustomerService customers;
    private final CustomerAddressService addresses;

    public CustomerController(CustomerService customers, CustomerAddressService addresses) {
        this.customers = customers;
        this.addresses = addresses;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerView register(@Valid @RequestBody RegisterCustomerRequest request) {
        return customers.register(request);
    }

    @GetMapping("/me")
    public CustomerView current() {
        return customers.current();
    }

    @PutMapping("/me")
    public CustomerView update(@Valid @RequestBody UpdateCustomerRequest request) {
        return customers.update(request);
    }

    @GetMapping("/me/addresses")
    public List<AddressView> addresses() {
        return addresses.list();
    }

    @PostMapping("/me/addresses")
    @ResponseStatus(HttpStatus.CREATED)
    public AddressView createAddress(@Valid @RequestBody AddressRequest request) {
        return addresses.create(request);
    }

    @PutMapping("/me/addresses/{id}")
    public AddressView updateAddress(@PathVariable Long id, @Valid @RequestBody AddressRequest request) {
        return addresses.update(id, request);
    }
}
