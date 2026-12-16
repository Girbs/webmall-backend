package com.webmall.company.IService;

import com.webmall.company.Model.Company;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public interface ICompanyService {
    public List<Company> findAll();
    public Optional<Company> findById(Long id);
    public Company save(Company company);
    public Company update(Long id, Company company);
    public void delete(Long id);
}
