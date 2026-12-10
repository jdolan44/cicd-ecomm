package com.fantastic.inventory;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import com.fantastic.inventory.entity.Product;
import com.fantastic.inventory.exception.ProductNotFoundException;
import com.fantastic.inventory.exception.ProductValidationException;
import com.fantastic.inventory.repository.InventoryReservationRepository;
import com.fantastic.inventory.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {
    @Mock ProductRepository repository;
    @Mock InventoryReservationRepository reservationRepository;
    @Spy SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    @InjectMocks ProductService service;

    //getAll tests

    @Test void getAllReturnsRepositoryProducts() {
        List<Product> products = List.of(product());
        when(repository.findAll()).thenReturn(products);
        assertSame(products, service.getAllProducts());
    }

    @Test void getAllReturnsEmptyList() {
        when(repository.findAll()).thenReturn(List.of());
        assertEquals(List.of(), service.getAllProducts());
    }

    //getById tests

    @Test void getByIdReturnsFoundProduct() {
        Product product = product();
        when(repository.findById(1L)).thenReturn(Optional.of(product));
        assertSame(product, service.getProductById(1L));
    }

    @Test void getByIdRejectsMissingProduct() {
        when(repository.findById(1L)).thenReturn(Optional.empty());
        assertThrows(ProductNotFoundException.class, () -> service.getProductById(1L));
    }

    //getByCategory tests

    @ParameterizedTest @ValueSource(strings = {"electronics", "Clothing", "BOOKS", "HOME", "BEAUTY"})
    void categoryReturnsMatchingProducts(String category) {
        List<Product> products = List.of(product());
        when(repository.findByCategoryIgnoreCase(category)).thenReturn(products);
        assertSame(products, service.getProductsByCategory(category));
    }

    @Test void categoryReturnsEmptyListWhenNoMatches() {
        when(repository.findByCategoryIgnoreCase("BOOKS")).thenReturn(List.of());
        assertEquals(List.of(), service.getProductsByCategory("BOOKS"));
    }

    @ParameterizedTest @NullAndEmptySource @ValueSource(strings = {" ", "FOOD"})
    void categoryRejectsInvalidCategory(String category) {
        assertThrows(ProductValidationException.class,
                () -> service.getProductsByCategory(category));
        verifyNoInteractions(repository);
    }

    //create tests

    @Test void createReturnsSavedProduct() {
        Product input = product();
        Product saved = product();
        when(repository.save(input)).thenReturn(saved);
        assertSame(saved, service.createProduct(input));
        verify(repository).save(input);
        assertEquals(1.0, meterRegistry.get("inventory.products.created").counter().count());
    }

    @Test void createDoesNotCountFailedSave() {
        Product input = product();
        when(repository.save(input)).thenThrow(new IllegalStateException("Save failed"));

        assertThrows(IllegalStateException.class, () -> service.createProduct(input));
        assertEquals(0.0, meterRegistry.get("inventory.products.created").counter().count());
    }

    @Test void createDefaultsNullDiscontinuedToFalse() {
        Product input = product();
        input.setDiscontinued(null);
        service.createProduct(input);
        assertEquals(false, input.getDiscontinued());
        verify(repository).save(input);
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void createPreservesExplicitDiscontinued(boolean discontinued) {
        Product input = product();
        input.setDiscontinued(discontinued);
        service.createProduct(input);
        assertEquals(discontinued, input.getDiscontinued());
    }

    static Stream<Arguments> invalidProducts() {
        return Stream.of(
                invalid("null name", p -> p.setName(null)),
                invalid("blank name", p -> p.setName("   ")),
                invalid("short name", p -> p.setName("ab")),
                invalid("long name", p -> p.setName("a".repeat(101))),
                invalid("null category", p -> p.setCategory(null)),
                invalid("unknown category", p -> p.setCategory("FOOD")),
                invalid("long description", p -> p.setDescription("a".repeat(501))),
                invalid("null price", p -> p.setUnitPrice(null)),
                invalid("zero price", p -> p.setUnitPrice(BigDecimal.ZERO)),
                invalid("negative price", p -> p.setUnitPrice(new BigDecimal("-1"))),
                invalid("null stock", p -> p.setStockQuantity(null)),
                invalid("negative stock", p -> p.setStockQuantity(-1))
        );
    }

    private static Arguments invalid(String label, Consumer<Product> change) {
        return Arguments.of(label, change);
    }

    @ParameterizedTest(name = "create rejects {0}") @MethodSource("invalidProducts")
    void createRejectsInvalidProduct(String label, Consumer<Product> change) {
        Product input = product();
        change.accept(input);
        assertThrows(ProductValidationException.class,
                () -> service.createProduct(input));
        verifyNoInteractions(repository);
    }

    @ParameterizedTest(name = "update rejects {0}") @MethodSource("invalidProducts")
    void updateRejectsInvalidProduct(String label, Consumer<Product> change) {
        Product existing = product();
        Product input = product();
        change.accept(input);
        when(repository.findById(1L)).thenReturn(Optional.of(existing));
        assertThrows(ProductValidationException.class,
                () -> service.updateProduct(1L, input));
        verify(repository, never()).save(any());
    }

    @ParameterizedTest @ValueSource(ints = {3, 100})
    void createAcceptsNameLengthBoundaries(int length) {
        Product input = product();
        input.setName("a".repeat(length));
        service.createProduct(input);
        verify(repository).save(input);
    }

    @ParameterizedTest @NullSource @ValueSource(strings = {"", "description"})
    void createAcceptsOptionalDescription(String description) {
        Product input = product();
        input.setDescription(description);
        service.createProduct(input);
        verify(repository).save(input);
    }

    @Test void createAcceptsMaximumDescriptionLength() {
        Product input = product();
        input.setDescription("a".repeat(500));
        service.createProduct(input);
        verify(repository).save(input);
    }

    @Test void createAcceptsZeroStock() {
        Product input = product();
        input.setStockQuantity(0);
        service.createProduct(input);
        verify(repository).save(input);
    }

    @Test void updateRejectsMissingProduct() {
        when(repository.findById(1L)).thenReturn(Optional.empty());
        assertThrows(ProductNotFoundException.class,
                () -> service.updateProduct(1L, product()));
        verify(repository, never()).save(any());
    }

    @Test void updateAppliesAllWritableFieldsToExistingProduct() {
        Product existing = product();
        Product input = new Product("Updated", "HOME", "New description", new BigDecimal("75"), 4);
        input.setDiscontinued(true);
        when(repository.findById(1L)).thenReturn(Optional.of(existing));
        service.updateProduct(1L, input);
        assertAll(
                () -> assertEquals(input.getName(), existing.getName()),
                () -> assertEquals(input.getCategory(), existing.getCategory()),
                () -> assertEquals(input.getDescription(), existing.getDescription()),
                () -> assertEquals(input.getUnitPrice(), existing.getUnitPrice()),
                () -> assertEquals(input.getStockQuantity(), existing.getStockQuantity()),
                () -> assertEquals(input.getDiscontinued(), existing.getDiscontinued()));
        verify(repository).save(existing);
    }

    @Test void updateReturnsRepositorySavedProduct() {
        Product existing = product();
        Product saved = product();
        when(repository.findById(1L)).thenReturn(Optional.of(existing));
        when(repository.save(existing)).thenReturn(saved);
        assertSame(saved, service.updateProduct(1L, product()));
    }

    @ParameterizedTest @ValueSource(strings = {"50", "100", "150"})
    void updateAcceptsPriceAtOrAboveHalfOriginal(String price) {
        Product input = product();
        input.setUnitPrice(new BigDecimal(price));
        when(repository.findById(1L)).thenReturn(Optional.of(product()));
        service.updateProduct(1L, input);
        verify(repository).save(any(Product.class));
    }

    @Test void updateRejectsPriceDecreaseBeyondHalf() {
        Product input = product();
        input.setUnitPrice(new BigDecimal("49.99"));
        when(repository.findById(1L)).thenReturn(Optional.of(product()));
        assertThrows(ProductValidationException.class, () -> service.updateProduct(1L, input));
        verify(repository, never()).save(any());
    }

    @ParameterizedTest @ValueSource(strings = {"99", "101"})
    void updateRejectsDiscontinuedPriceChange(String price) {
        Product existing = product();
        existing.setDiscontinued(true);
        Product input = product();
        input.setUnitPrice(new BigDecimal(price));
        when(repository.findById(1L)).thenReturn(Optional.of(existing));
        assertThrows(ProductValidationException.class, () -> service.updateProduct(1L, input));
        verify(repository, never()).save(any());
    }

    @Test void updateAllowsPriceChangeIfUpdateDiscontinuesIt() {
        Product existing = product();
        existing.setDiscontinued(false);
        Product input = product();
        input.setUnitPrice(new BigDecimal("120.00"));
        input.setDiscontinued(true);
        when(repository.findById(1L)).thenReturn(Optional.of(existing));

        service.updateProduct(1L, input);

        assertAll(
                () -> assertEquals(0, new BigDecimal("120.00").compareTo(existing.getUnitPrice())),
                () -> assertEquals(true, existing.getDiscontinued()));
        verify(repository).save(existing);
    }

    @Test void updateAllowsStockIncreaseIfUpdateDiscontinuesIt() {
        Product existing = product();
        existing.setDiscontinued(false);
        Product input = product();
        input.setStockQuantity(15);
        input.setDiscontinued(true);
        when(repository.findById(1L)).thenReturn(Optional.of(existing));

        service.updateProduct(1L, input);

        assertAll(
                () -> assertEquals(15, existing.getStockQuantity()),
                () -> assertEquals(true, existing.getDiscontinued()));
        verify(repository).save(existing);
    }

    @Test void updateRejectsDiscontinuedStockIncrease() {
        Product existing = product();
        existing.setDiscontinued(true);
        Product input = product();
        input.setStockQuantity(11);
        when(repository.findById(1L)).thenReturn(Optional.of(existing));
        assertThrows(ProductValidationException.class, () -> service.updateProduct(1L, input));
        verify(repository, never()).save(any());
    }

    @ParameterizedTest @ValueSource(ints = {0, 10})
    void updateAcceptsDiscontinuedStockAtOrBelowOriginal(int stock) {
        Product existing = product();
        existing.setDiscontinued(true);
        Product input = product();
        input.setUnitPrice(new BigDecimal("100.00"));
        input.setStockQuantity(stock);
        when(repository.findById(1L)).thenReturn(Optional.of(existing));
        service.updateProduct(1L, input);
        verify(repository).save(existing);
    }

    @Test void updateAcceptsNullExistingDiscontinued() {
        Product existing = product();
        existing.setDiscontinued(null);
        when(repository.findById(1L)).thenReturn(Optional.of(existing));
        service.updateProduct(1L, product());
        verify(repository).save(existing);
    }

    @Test void deleteRemovesExistingProduct() {
        when(repository.existsById(1L)).thenReturn(true);
        service.deleteProduct(1L);
        verify(repository).deleteById(1L);
    }

    @Test void deleteRejectsMissingProduct() {
        when(repository.existsById(1L)).thenReturn(false);
        assertThrows(ProductNotFoundException.class,
                () -> service.deleteProduct(1L));
        verify(repository, never()).deleteById(anyLong());
    }

    private static Product product() {
        return new Product("Laptop", "ELECTRONICS", "Description", new BigDecimal("100"), 10);
    }
}
