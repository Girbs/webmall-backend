package com.webmall.inventory.DTO;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AllProductDTO {
//    private static ModelMapper mapper = new ModelMapper();
    private Long idProduct;
    private String productName;
    private String photo;
   // private Long IdProductCategory;
//   public static AllProductDTO fromEntity(Product product) {
//       AllProductDTO allProductDTO = mapper.map(product, AllProductDTO.class);
//       return allProductDTO;
//   }
//
//    public static Product  toEntity(AllProductDTO allProductDTO) {
//        Product p = mapper.map(allProductDTO, Product.class);
//        return p;
//    }

}
