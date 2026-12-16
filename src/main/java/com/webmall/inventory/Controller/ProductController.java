package com.webmall.inventory.Controller;

import com.webmall.inventory.DTO.ProductDTO;
import com.webmall.inventory.IController.IProductController;
import com.webmall.inventory.Model.Product;
import com.webmall.inventory.Service.ProductService;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ProductController implements IProductController {

    @Autowired
    private ProductService productService;

    @Override
    public String myEndpoint() {
        return "Hello, World!";
    }

    @Override
    public ResponseEntity<Product> createproduct(Product product) {

        Product productdb = productService.save(product);
        return ResponseEntity.ok(productdb);
    }

    @Override
    public List<Product> getAllProduct() {

            return productService.getAllProducts();

    }

    @Override
    public ProductDTO getProductById(Long id) {
        return null;
    }

    @Override
    public ResponseEntity<ProductDTO> updateProduct(ProductDTO productDTO, Long id) {
        return null;
    }

    @Override
    public ResponseEntity<String> deleteProduct(Long id) {
        return null;
    }
//
//    @Override
//    public Product save(Product product) {
//        return productServiceimpl.save(product);
//    }
//
//    @Override
//    public ResponseEntity<ProductDTO> createproductDTO(ProductDTO productDTO) {
//        return new ResponseEntity<>(productServiceimpl.createProduct(productDTO), HttpStatus.CREATED);
//    }
//
//    @Override
//    public List<ProductDTO> getAllProduct() {
//        return productServiceimpl.() ;
//    }
//
//    @Override
//    public ProductDTO getProductById(Long id) {
//        return productServiceimpl.getProductById(id);
//    }
//
//    @Override
//    public ResponseEntity<ProductDTO> updateProduct(ProductDTO productDTO, Long id) {
//        ProductDTO p = productServiceimpl.updateProduct(productDTO, id);
//        return new ResponseEntity<>(p, HttpStatus.OK);
//    }
//
//    @Override
//    public ResponseEntity<String> deleteProduct(Long id) {
//        productServiceimpl.deleteProduct(id);
//        return new ResponseEntity<>("Product has been deleted", HttpStatus.OK);
//    }
//
//
//    @Override
//    public List<Product> findAll() {
//        System.out.print(productServiceimpl.findAll());
//        return productServiceimpl.findAll();
//    }
//
//
//    @Override
//    public Optional<Product> findById(Long id) {
//        return  productServiceimpl.findById(id);
//    }
//
//    @Override
//    public void delete(Long id) {
//        productServiceimpl.delete(id);
//    }

}
