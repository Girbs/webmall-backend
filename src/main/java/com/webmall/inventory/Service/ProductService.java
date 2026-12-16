package com.webmall.inventory.Service;

import com.webmall.inventory.DTO.ProductDTO;
import com.webmall.inventory.IService.IProductService;
import com.webmall.inventory.Model.Product;
import com.webmall.inventory.Repository.ProductRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class ProductService implements IProductService {

    @Autowired
    private ProductRepository productRepository;

    @Override
    public List<Product> findAll() {
        return null;
    }

    @Override
    public Optional<Product> findById(Long id) {
        return Optional.empty();
    }

    @Override
    public Product save(Product product) {
        return productRepository.save(product);
    }

    @Override
    public Product update(Long id, Product product) {
        return null;
    }

    @Override
    public void delete(Long id) {

    }

    @Override
    public ProductDTO createProduct(ProductDTO productDTO) {
        return null;
    }

    @Override
    public List<Product> getAllProducts() {
        return productRepository.findAll();
    }

    @Override
    public ProductDTO getProductById(Long id) {
        return null;
    }

    @Override
    public ProductDTO updateProduct(ProductDTO productDTO, Long id) {
        return null;
    }

    @Override
    public void deleteProduct(Long id) {

    }
////    private static ModelMapper mapper = new ModelMapper();
//    @Override
//    public List<Product> findAll() {
//        return productRepository.findAll();
//    }
//
//    @Override
//    public Optional<Product> findById(Long id) {
//        return productRepository.findById(id);
//    }
//
//    @Override
//    public Product save(Product product) {
//        return productRepository.save(product);
//    }
//
//    @Override
//    public Product update(Long id, Product product) {
//      return  productRepository.save(product);
//    }
//
//    @Override
//    public void delete(Long id) {
//        productRepository.deleteById(id);
//    }
//
//    @Override
//    public ProductDTO createProduct(ProductDTO productDTO) {
//        //convert entity to DTO
//        Product p = toEntity(productDTO);
//        Product newProduct = productRepository.save(p);
//        //convert  DTO to entity
//        ProductDTO productResponse =  fromEntity(newProduct);
//        return productResponse;
//    }
//
//    @Override
//    public List<ProductDTO> getAllProducts() {
//       List<Product> products = productRepository.findAll();
//       return  products.stream().map(product -> fromEntity(product) ).collect(Collectors.toList());
//    }
//
//    @Override
//    public ProductDTO getProductById(Long id) {
//       Product product = productRepository.findById(id).orElseThrow();
//        return fromEntity(product);
//    }
//
//    @Override
//    public ProductDTO updateProduct(ProductDTO productDTO, Long id) {
//        Product product = productRepository.findById(id).orElseThrow();
//        product.setProductName(productDTO.getProductName());
//        product.setPhoto(productDTO.getPhoto());
//        Product p = productRepository.save(product);
//        return fromEntity(p);
//    }
//
//    @Override
//    public void deleteProduct(Long id) {
//        if(id!=null){
//            Product product = productRepository.findById(id).orElseThrow();
//            productRepository.delete(product);
//        }
//    }
//
//    public static ProductDTO fromEntity(Product product) {
//        ProductDTO productDTO = mapper.map(product, ProductDTO.class);
//        return productDTO;
//    }
//
//    public static Product  toEntity(ProductDTO productDTO) {
//        Product p = mapper.map(productDTO, Product.class);
//        return p;
//    }
}
