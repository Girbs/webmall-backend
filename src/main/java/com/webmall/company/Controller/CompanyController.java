package com.webmall.company.Controller;

import com.webmall.company.IController.ICompanyController;
import com.webmall.company.Model.Company;
import com.webmall.company.Service.CompanyService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class CompanyController implements ICompanyController {

    @Autowired
    private CompanyService companyService;
    @Override
    public ResponseEntity<Company> createCompany(Company company) {
        Company savedCompany = companyService.save(company);
        return ResponseEntity.ok(savedCompany);
    }

    @Override
    public List<Company> getAllCompanies() {
        return companyService.findAll();
    }

    @Override
    public Company getCompanyById(Long id) {
        return null;
    }

    @Override
    public ResponseEntity<Company> updateCompany(Company companyDTO, Long id) {
        return null;
    }

    @Override
    public ResponseEntity<String> deleteCompany(Long id) {
        return null;
    }
}
