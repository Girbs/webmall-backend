package com.webmall.company.IController;

import com.webmall.company.Model.Company;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RequestMapping("/webmall/api/v1/company")
public interface ICompanyController {
    @PostMapping("/new")
    public ResponseEntity<Company> createCompany(@RequestBody Company company);
    @GetMapping(value = "/all", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<Company> getAllCompanies();
    @GetMapping("/{id}")
    public  Company getCompanyById(@PathVariable(name="id") Long id);
    @PutMapping("/{id}")
    public  ResponseEntity<Company> updateCompany(@RequestBody Company companyDTO, @PathVariable(name = "id") Long id);
    @DeleteMapping("/{id}")
    ResponseEntity<String> deleteCompany(@PathVariable (name="id") Long id);
}
