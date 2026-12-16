package com.webmall.inventory.IService;

import com.webmall.inventory.DTO.ProductDTO;
import com.webmall.inventory.Model.Product;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;
import java.util.Optional;

public interface IProductService {

    public List<Product> findAll();
    public Optional<Product> findById(Long id);
    public Product save(Product product);
    public Product update(Long id, Product product);
    public void delete(Long id);

    ProductDTO createProduct(ProductDTO productDTO);
    List<Product> getAllProducts();
    ProductDTO getProductById(Long id);
    ProductDTO updateProduct(ProductDTO productDTO, Long id);
    void deleteProduct(Long id);

}
