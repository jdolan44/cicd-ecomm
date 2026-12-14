package com.fantastic.inventory;

import tools.jackson.databind.JsonNode;
import com.fantastic.inventory.entity.Product;
import com.fantastic.inventory.repository.ProductRepository;
import com.fantastic.inventory.transfer.ProductRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@AutoConfigureTestRestTemplate
class ProductControllerIntegrationTest extends PostgresIntegrationTestBase {
    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private ProductRepository repository;

    private Long productId;

    @BeforeEach
    void authenticateAdmin() {
        when(jwtDecoder.decode("admin-token")).thenReturn(Jwt.withTokenValue("admin-token")
                .header("alg", "RS256").subject("test-admin")
                .claim("realm_access", Map.of("roles", List.of("admin"))).build());
    }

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
        ProductRequest request = request(discontinued, price, stock, name);

        ResponseEntity<Product> response = rest.exchange("/api/v1/products/{id}", HttpMethod.PUT,
                adminRequest(request), Product.class, original.getId());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertProduct(response.getBody(), original.getId(), request.toProduct());
        assertProduct(repository.findById(original.getId()).orElseThrow(), original.getId(), request.toProduct());
    }

    private void assertRejectedUpdate(boolean discontinued,
            String price, int stock, String error) {
        Product original = saveProduct(discontinued);

        ResponseEntity<JsonNode> response = update(original.getId(),
                request(discontinued, price, stock, original.getName()));

        assertError(response, HttpStatus.BAD_REQUEST, error);
        assertProduct(repository.findById(original.getId()).orElseThrow(), original.getId(), original);
    }

    @Test
    void n1_missingProductReturns404AndDoesNotCreateProduct() {
        Product original = saveProduct(false);
        // Use a real generated ID, then remove its row so absence is guaranteed.
        repository.deleteById(original.getId());
        assertThat(repository.findById(original.getId())).isEmpty();
        long countBefore = repository.count();

        ResponseEntity<JsonNode> response = update(original.getId(), request(false, "100.00", 10, "Laptop"));

        assertError(response, HttpStatus.NOT_FOUND, "Product with ID " + original.getId() + " not found");
        assertThat(repository.findById(original.getId())).isEmpty();
        assertThat(repository.count()).isEqualTo(countBefore);
    }

    private ResponseEntity<JsonNode> update(Long id, ProductRequest request) {
        return rest.exchange("/api/v1/products/{id}", HttpMethod.PUT,
                adminRequest(request), JsonNode.class, id);
    }

    private static HttpEntity<ProductRequest> adminRequest(ProductRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("admin-token");
        return new HttpEntity<>(request, headers);
    }

    private Product saveProduct(boolean discontinued) {
        Product saved = repository.saveAndFlush(request(discontinued, "100.00", 10, "Laptop").toProduct());
        productId = saved.getId();
        return saved;
    }

    private static ProductRequest request(boolean discontinued, String price, int stock, String name) {
        return new ProductRequest(name, "ELECTRONICS", "Description", new BigDecimal(price), stock, discontinued);
    }

    private static void assertError(ResponseEntity<JsonNode> response, HttpStatus status, String message) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("error").asString()).isEqualTo(message);
    }

    private static void assertProduct(Product actual, Long id, Product expected) {
        assertThat(actual).isNotNull();
        assertThat(actual.getId()).isEqualTo(id);
        assertThat(actual.getUnitPrice()).isEqualByComparingTo(expected.getUnitPrice());
        assertThat(actual).usingRecursiveComparison().ignoringFields("id", "unitPrice").isEqualTo(expected);
    }
}
