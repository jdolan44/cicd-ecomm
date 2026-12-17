package com.fantastic.inventory;

import com.fantastic.inventory.entity.Product;
import com.fantastic.inventory.exception.ProductValidationException;
import com.fantastic.inventory.repository.ProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;

class ProductServiceIntegrationTest extends PostgresIntegrationTestBase {
    @Autowired private ProductService service;
    @Autowired private ProductRepository repository;

    private Long productId;

    @AfterEach
    void cleanUp() {
        if (productId != null) {
            repository.deleteById(productId);
        }
    }

    @Test
    void p1_acceptsDecreaseOf40Percent() {
        assertAcceptedUpdate(false, "60.00", 10, "Laptop");
    }

    @Test
    void p2_acceptsDecreaseOfExactly50Percent() {
        assertAcceptedUpdate(false, "50.00", 10, "Laptop");
    }

    @Test
    void p3_rejectsDecreaseJustOver50Percent() {
        assertRejectedUpdate(false, "49.99", 10,
                "Product price cannot be decreased by more than 50% in one update");
    }

    @Test
    void p4_acceptsPriceIncrease() {
        assertAcceptedUpdate(false, "150.00", 10, "Laptop");
    }

    @Test
    void d1_rejectsDiscontinuedStockIncrease() {
        assertRejectedUpdate(true, "100.00", 15,
                "The stock quantity of a discontinued product cannot be increased");
    }

    @Test
    void d2_acceptsDiscontinuedStockDecrease() {
        assertAcceptedUpdate(true, "100.00", 5, "Laptop");
    }

    @Test
    void d3_rejectsDiscontinuedPriceIncrease() {
        assertRejectedUpdate(true, "120.00", 10,
                "The price of a discontinued product cannot be modified");
    }

    @Test
    void d4_rejectsDiscontinuedPriceDecrease() {
        assertRejectedUpdate(true, "90.00", 10,
                "The price of a discontinued product cannot be modified");
    }

    @Test
    void d5_acceptsDiscontinuedNameChangeOnly() {
        assertAcceptedUpdate(true, "100.00", 10, "Renamed laptop");
    }
    private void assertAcceptedUpdate(boolean discontinued,
                                   String price, int stock, String name) {
        Product original = saveProduct(discontinued);
        Product update = product(discontinued, price, stock, name);

        Product result = service.updateProduct(original.getId(), update);

        assertProduct(result, original.getId(), update);
        assertProduct(repository.findById(original.getId()).orElseThrow(), original.getId(), update);
    }

    private void assertRejectedUpdate(boolean discontinued,
                                              String price, int stock, String error) {
        Product original = saveProduct(discontinued);
        Product update = product(discontinued, price, stock, original.getName());

        ProductValidationException exception = assertThrowsExactly(ProductValidationException.class,
                () -> service.updateProduct(original.getId(), update));

        assertThat(exception).hasMessage(error);
        assertProduct(repository.findById(original.getId()).orElseThrow(), original.getId(), original);
    }

    private Product saveProduct(boolean discontinued) {
        Product saved = repository.saveAndFlush(product(discontinued, "100.00", 10, "Laptop"));
        productId = saved.getId();
        return saved;
    }

    private static Product product(boolean discontinued, String price, int stock, String name) {
        Product product = new Product(name, "ELECTRONICS", "Description", new BigDecimal(price), stock);
        product.setDiscontinued(discontinued);
        return product;
    }

    private static void assertProduct(Product actual, Long id, Product expected) {
        assertThat(actual.getId()).isEqualTo(id);
        assertThat(actual.getUnitPrice()).isEqualByComparingTo(expected.getUnitPrice());
        assertThat(actual).usingRecursiveComparison().ignoringFields("id", "unitPrice").isEqualTo(expected);
    }
}
