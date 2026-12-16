package com.webmall.inventory.IService;

import com.webmall.inventory.DTO.ProductCategoryDTO;
import com.webmall.inventory.Model.ProductCategory;

import java.util.List;
import java.util.Optional;

public interface IProductCategoryService {

    public List<ProductCategory> findAll();
    public Optional<ProductCategory> findById(Long id);
    public ProductCategory save(ProductCategory productCategory);
    public ProductCategory update(Long id, ProductCategory productCategory);
    public void delete(Long id);
    public List<ProductCategory> findAllAllProductDategoryDTO();

    ProductCategoryDTO createProductCategory(ProductCategoryDTO productCategoryDTO);
    List<ProductCategoryDTO> getAllProductCategories();
    ProductCategoryDTO getProductCategoryById(Long id);
    ProductCategoryDTO updateProductCategory(ProductCategoryDTO productCategoryDTO, Long id);
    void deleteProductCategory(Long id);
}
