package com.webmall.inventory.Service;


import com.webmall.inventory.DTO.ProductCategoryDTO;
import com.webmall.inventory.IService.IProductCategoryService;
import com.webmall.inventory.Model.ProductCategory;
import com.webmall.inventory.Repository.ProductCategoryRepository;
//import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class ProductCategoryService implements IProductCategoryService {
   @Autowired
    private ProductCategoryRepository productCategoryRepository;

    @Override
    public List<ProductCategory> findAll() {
        return null;
    }

    @Override
    public Optional<ProductCategory> findById(Long id) {
        return Optional.empty();
    }

    @Override
    public ProductCategory save(ProductCategory productCategory) {
        return null;
    }

    @Override
    public ProductCategory update(Long id, ProductCategory productCategory) {
        return null;
    }

    @Override
    public void delete(Long id) {

    }

    @Override
    public List<ProductCategory> findAllAllProductDategoryDTO() {
        return null;
    }

    @Override
    public ProductCategoryDTO createProductCategory(ProductCategoryDTO productCategoryDTO) {
        return null;
    }

    @Override
    public List<ProductCategoryDTO> getAllProductCategories() {
        return null;
    }

    @Override
    public ProductCategoryDTO getProductCategoryById(Long id) {
        return null;
    }

    @Override
    public ProductCategoryDTO updateProductCategory(ProductCategoryDTO productCategoryDTO, Long id) {
        return null;
    }

    @Override
    public void deleteProductCategory(Long id) {

    }
////    private static ModelMapper mapper = new ModelMapper();
//
//    @Override
//    public List<ProductCategory> findAll() {
//        return productCategoryRepository.findAll();
//    }
//
//    @Override
//    public Optional<ProductCategory> findById(Long id) {
//        return Optional.empty();
//    }
//
//    @Override
//    public ProductCategory save(ProductCategory productCategory) {
//        return productCategoryRepository.save(productCategory);
//    }
//
//    @Override
//    public ProductCategory update(Long id, ProductCategory productCategory) {
//        return null;
//    }
//
//    @Override
//    public void delete(Long id) {
//
//    }
//
//    @Override
//    public List<ProductCategory> findAllAllProductDategoryDTO() {
//        List<ProductCategory> categories = productCategoryRepository.findAll();
////        for (ProductCategory category : categories) {
////            Hibernate.initialize(category.getProducts());
////        }
//        return categories;
//    }
//
//    public void  saveCategory(ProductCategory productCategory) {
//       productCategoryRepository.save(productCategory);
//
//    }
//
//    @Override
//    public ProductCategoryDTO createProductCategory(ProductCategoryDTO productCategoryDTO) {
//        //convert entity to DTO
//        ProductCategory p = toEntity(productCategoryDTO);
//        ProductCategory newProductCategory = productCategoryRepository.save(p);
//        //convert  DTO to entity
//        ProductCategoryDTO productResponse =  fromEntity(newProductCategory);
//        return productResponse;
//    }
//
//    @Override
//    public List<ProductCategoryDTO> getAllProductCategories() {
//        List<ProductCategory> productCategories = productCategoryRepository.findAll();
//        return  productCategories.stream().map(category -> fromEntity(category) ).collect(Collectors.toList());
//    }
//
//    @Override
//    public ProductCategoryDTO getProductCategoryById(Long id) {
//        ProductCategory productCategory = productCategoryRepository.findById(id).orElseThrow();
//        return fromEntity(productCategory);
//    }
//
//    @Override
//    public ProductCategoryDTO updateProductCategory(ProductCategoryDTO productCategoryDTO, Long id) {
//        ProductCategory productCategory = productCategoryRepository.findById(id).orElseThrow();
//        productCategory.setCategoryName(productCategoryDTO.getCategoryName());
//        productCategory.setDescription(productCategoryDTO.getDescription());
//        ProductCategory p = productCategoryRepository.save(productCategory);
//        return fromEntity(p);
//    }
//
//    @Override
//    public void deleteProductCategory(Long id) {
//        if(id!=null) {
//            ProductCategory productCategory = productCategoryRepository.findById(id).orElseThrow();
//            try{
//                productCategoryRepository.delete(productCategory);
//            }catch(Exception e){
//                System.out.printf("Error is"+ e);
//            }
//        }
//    }
//
//    public static ProductCategoryDTO fromEntity(ProductCategory productCategory) {
//        ProductCategoryDTO productCategoryDTO = mapper.map(productCategory, ProductCategoryDTO.class);
//        return productCategoryDTO;
//    }
//
//    public static ProductCategory  toEntity(ProductCategoryDTO productCategoryDTO) {
//        ProductCategory p = mapper.map(productCategoryDTO, ProductCategory.class);
//        return p;
//    }

}
