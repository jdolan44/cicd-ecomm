package com.fantastic.inventory;

import com.fantastic.inventory.entity.Product;
import com.fantastic.inventory.exception.ProductNotFoundException;
import com.fantastic.inventory.exception.ProductValidationException;
import com.fantastic.inventory.transfer.ProductRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductControllerTest {
    @Mock ProductService service;
    @InjectMocks ProductController controller;

    //getAll tests

    @Test void getAllReturnsServiceProducts() {
        List<Product> products = List.of(new Product());
        when(service.getAllProducts()).thenReturn(products);
        assertSame(products, controller.getAllProducts());
    }

    @Test void getAllReturnsEmptyList() {
        when(service.getAllProducts()).thenReturn(List.of());
        assertEquals(List.of(), controller.getAllProducts());
    }

    //getById tests

    @Test void getByIdReturnsServiceProduct() {
        Product product = new Product();
        when(service.getProductById(42L)).thenReturn(product);
        assertSame(product, controller.getProductById(42L));
    }

    @Test void getByIdPropagatesNotFound() {
        ProductNotFoundException failure = new ProductNotFoundException(42L);
        when(service.getProductById(42L)).thenThrow(failure);
        assertSame(failure, assertThrows(ProductNotFoundException.class, () -> controller.getProductById(42L)));
    }

    // getProductsByCategory tests

    @Test void categoryReturnsServiceProducts() {
        List<Product> products = List.of(new Product());
        when(service.getProductsByCategory("BOOKS")).thenReturn(products);
        assertSame(products, controller.getProductsByCategory("BOOKS"));
    }

    @Test void categoryReturnsEmptyList() {
        when(service.getProductsByCategory("BOOKS")).thenReturn(List.of());
        assertEquals(List.of(), controller.getProductsByCategory("BOOKS"));
    }

    @Test void categoryPropagatesValidationFailure() {
        ProductValidationException failure = new ProductValidationException("Invalid product category");
        when(service.getProductsByCategory("FOOD")).thenThrow(failure);
        assertSame(failure, assertThrows(ProductValidationException.class,
                () -> controller.getProductsByCategory("FOOD")));
    }

    //createProduct tests

    @Test void createReturnsServiceProduct() {
        Product saved = new Product();
        when(service.createProduct(any(Product.class))).thenReturn(saved);
        assertSame(saved, controller.createProduct(request(true)));
    }

    @ParameterizedTest @NullSource @ValueSource(booleans = {true, false})
    void createConvertsRequestFields(Boolean discontinued) {
        ProductRequest request = request(discontinued);
        controller.createProduct(request);
        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(service).createProduct(captor.capture());
        assertRequestFields(request, captor.getValue());
    }

    @Test void createPropagatesValidationFailure() {
        ProductValidationException failure = new ProductValidationException("Invalid product");
        when(service.createProduct(any(Product.class))).thenThrow(failure);
        assertSame(failure, assertThrows(ProductValidationException.class,
                () -> controller.createProduct(request(false))));
    }

    //updateProduct tests

    @Test void updateReturnsServiceProduct() {
        Product saved = new Product();
        when(service.updateProduct(eq(42L), any(Product.class))).thenReturn(saved);
        assertSame(saved, controller.updateProduct(42L, request(true)));
    }

    @ParameterizedTest @NullSource @ValueSource(booleans = {true, false})
    void updatePassesIdAndConvertedRequest(Boolean discontinued) {
        ProductRequest request = request(discontinued);
        controller.updateProduct(42L, request);
        ArgumentCaptor<Product> captor = ArgumentCaptor.forClass(Product.class);
        verify(service).updateProduct(eq(42L), captor.capture());
        assertRequestFields(request, captor.getValue());
    }

    @Test void updatePropagatesNotFound() {
        ProductNotFoundException failure = new ProductNotFoundException(42L);
        when(service.updateProduct(eq(42L), any(Product.class))).thenThrow(failure);
        assertSame(failure, assertThrows(ProductNotFoundException.class,
                () -> controller.updateProduct(42L, request(false))));
    }

    @Test void updatePropagatesValidationFailure() {
        ProductValidationException failure = new ProductValidationException("Invalid product");
        when(service.updateProduct(eq(42L), any(Product.class))).thenThrow(failure);
        assertSame(failure, assertThrows(ProductValidationException.class,
                () -> controller.updateProduct(42L, request(false))));
    }

    // deleteProduct tests

    @Test void deleteDelegatesToService() {
        controller.deleteProduct(42L);
        verify(service).deleteProduct(42L);
    }

    @Test void deletePropagatesNotFound() {
        ProductNotFoundException failure = new ProductNotFoundException(42L);
        doThrow(failure).when(service).deleteProduct(42L);
        assertSame(failure, assertThrows(ProductNotFoundException.class, () -> controller.deleteProduct(42L)));
    }

    //helper methods

    private static ProductRequest request(Boolean discontinued) {
        return new ProductRequest("Laptop", "ELECTRONICS", "Description", new BigDecimal("100"), 10, discontinued);
    }

    private static void assertRequestFields(ProductRequest request, Product product) {
        assertAll(
                () -> assertEquals(request.name(), product.getName()),
                () -> assertEquals(request.category(), product.getCategory()),
                () -> assertEquals(request.description(), product.getDescription()),
                () -> assertEquals(request.unitPrice(), product.getUnitPrice()),
                () -> assertEquals(request.stockQuantity(), product.getStockQuantity()),
                () -> assertEquals(request.discontinued() != null && request.discontinued(), product.getDiscontinued()),
                () -> assertNull(product.getId()));
    }
}
