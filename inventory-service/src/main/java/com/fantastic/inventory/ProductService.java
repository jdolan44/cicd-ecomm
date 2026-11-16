package com.fantastic.inventory;

import com.fantastic.inventory.entity.Product;
import com.fantastic.inventory.exception.ProductNotFoundException;
import com.fantastic.inventory.exception.ProductValidationException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

@Service
public class ProductService {

    private final ProductRepository repository;

    public ProductService(ProductRepository repository) {
        this.repository = repository;
    }

    // --------------------
    // GET ALL
    // --------------------

    public List<Product> getAllProducts() {
        return repository.findAll();
    }

    // --------------------
    // GET BY ID
    // --------------------

    public Product getProductById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
    }

    // --------------------
    // GET BY CATEGORY
    // --------------------

    public List<Product> getProductsByCategory(String category) {

        if (!isValidCategory(category)) {
            throw new ProductValidationException("Invalid product category");
        }

        return repository.findByCategoryIgnoreCase(category);
    }

    // --------------------
    // CREATE
    // --------------------

    public Product createProduct(Product product) {

        validateProduct(product);

        // discontinued defaults to false
        if (product.getDiscontinued() == null) {
            product.setDiscontinued(false);
        }

        return repository.save(product);
    }

    // --------------------
    // UPDATE
    // --------------------

    public Product updateProduct(Long id, Product updatedProduct) {

        Product existingProduct = repository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));

        // Validate the new data first
        validateProduct(updatedProduct);

        /*
         * BUSINESS RULE 1:
         *
         * A discontinued product cannot have its price modified.
         */
        if (Boolean.TRUE.equals(existingProduct.getDiscontinued())) {

            if (updatedProduct.getUnitPrice()
                    .compareTo(existingProduct.getUnitPrice()) != 0) {

                throw new ProductValidationException(
                        "The price of a discontinued product cannot be modified"
                );
            }

            /*
             * BUSINESS RULE 2:
             *
             * A discontinued product cannot have its stock increased.
             */
            if (updatedProduct.getStockQuantity()
                    > existingProduct.getStockQuantity()) {

                throw new ProductValidationException(
                        "The stock quantity of a discontinued product cannot be increased"
                );
            }
        }

        /*
         * BUSINESS RULE 3:
         *
         * Price cannot be decreased by more than 50%
         * in a single update.
         */
        validatePriceDecrease(
                existingProduct.getUnitPrice(),
                updatedProduct.getUnitPrice()
        );

        // Apply the update
        existingProduct.setName(updatedProduct.getName());
        existingProduct.setCategory(updatedProduct.getCategory());
        existingProduct.setDescription(updatedProduct.getDescription());
        existingProduct.setUnitPrice(updatedProduct.getUnitPrice());
        existingProduct.setStockQuantity(updatedProduct.getStockQuantity());
        existingProduct.setDiscontinued(updatedProduct.getDiscontinued());

        return repository.save(existingProduct);
    }

    // --------------------
    // DELETE
    // --------------------

    public void deleteProduct(Long id) {

        if (!repository.existsById(id)) {
            throw new ProductNotFoundException(id);
        }

        repository.deleteById(id);
    }

    // ==================================================
    // VALIDATION METHODS
    // ==================================================

    private void validateProduct(Product product) {

        // Name: required, 3-100 characters
        if (product.getName() == null ||
                product.getName().isBlank() ||
                product.getName().length() < 3 ||
                product.getName().length() > 100) {

            throw new ProductValidationException(
                    "Product name must be between 3 and 100 characters"
            );
        }

        // Category: required and must be allowed
        if (!isValidCategory(product.getCategory())) {
            throw new ProductValidationException(
                    "Category must be ELECTRONICS, CLOTHING, BOOKS, HOME, or BEAUTY"
            );
        }

        // Description: optional, but max 500 characters
        if (product.getDescription() != null &&
                product.getDescription().length() > 500) {

            throw new ProductValidationException(
                    "Description cannot exceed 500 characters"
            );
        }

        // Price: required and > 0
        if (product.getUnitPrice() == null ||
                product.getUnitPrice().compareTo(BigDecimal.ZERO) <= 0) {

            throw new ProductValidationException(
                    "Unit price must be greater than 0"
            );
        }

        // Stock: required and >= 0
        if (product.getStockQuantity() == null ||
                product.getStockQuantity() < 0) {

            throw new ProductValidationException(
                    "Stock quantity must be greater than or equal to 0"
            );
        }
    }

    private boolean isValidCategory(String category) {

        if (category == null) {
            return false;
        }

        return category.equalsIgnoreCase("ELECTRONICS") ||
                category.equalsIgnoreCase("CLOTHING") ||
                category.equalsIgnoreCase("BOOKS") ||
                category.equalsIgnoreCase("HOME") ||
                category.equalsIgnoreCase("BEAUTY");
    }

    private void validatePriceDecrease(
            BigDecimal oldPrice,
            BigDecimal newPrice) {

        // Lowest legal price is 50% of the current price
        BigDecimal minimumAllowedPrice =
                oldPrice.multiply(new BigDecimal("0.50"));

        if (newPrice.compareTo(minimumAllowedPrice) < 0) {
            throw new ProductValidationException(
                    "Product price cannot be decreased by more than 50% in one update"
            );
        }
    }
}
