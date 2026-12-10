package com.fantastic.inventory;

import com.fantastic.inventory.entity.InventoryReservation;
import com.fantastic.inventory.entity.Product;
import com.fantastic.inventory.events.InventoryEventFactory;
import com.fantastic.inventory.events.InventoryEventFactory.ReservedItem;
import com.fantastic.inventory.exception.ProductNotFoundException;
import com.fantastic.inventory.exception.ProductValidationException;
import com.fantastic.inventory.repository.InventoryEventRepository;
import com.fantastic.inventory.repository.InventoryReservationRepository;
import com.fantastic.inventory.repository.ProductRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.UnaryOperator;

@Service
public class ProductService {

    private final ProductRepository repository;

    private final InventoryEventFactory eventFactory;

    private final InventoryEventRepository eventRepository;

    private final InventoryReservationRepository reservationRepository;
    private final Counter productsCreated;

    public ProductService(ProductRepository repository, InventoryEventFactory eventFactory,
                          InventoryEventRepository eventRepository,
                          InventoryReservationRepository reservationRepository, MeterRegistry meterRegistry) {
        this.repository = repository;
        this.eventFactory = eventFactory;
        this.eventRepository = eventRepository;
        this.reservationRepository = reservationRepository;
        this.productsCreated = Counter.builder("inventory.products.created")
                .description("Products added to the inventory catalog")
                .register(meterRegistry);
    }

    @Transactional
    public void reserveInventory(UUID orderId, List<ReservedItem> items) {
        if (items.isEmpty()) {
            throw new ProductValidationException("An order must contain at least one item");
        }
        Map<Long, Long> requested = new TreeMap<>();
        for (ReservedItem item : items) {
            if (item.productId() <= 0 || item.quantity() <= 0) {
                throw new ProductValidationException("Product IDs and quantities must be positive");
            }
            requested.merge(item.productId(), (long) item.quantity(), Long::sum);
        }

        InventoryReservation reservation = lockReservation(orderId);
        if (reservation.getStatus() != InventoryReservation.Status.PENDING) {
            return;
        }

        Map<Long, Product> products = new LinkedHashMap<>();
        List<Long> unavailable = new ArrayList<>();
        requested.forEach((id, quantity) -> {
            Product product = repository.findForUpdate(id).orElse(null);
            if (product == null || Boolean.TRUE.equals(product.getDiscontinued())
                    || product.getStockQuantity() == null || product.getStockQuantity() < quantity) {
                unavailable.add(id);
            } else {
                products.put(id, product);
            }
        });

        if (!unavailable.isEmpty()) {
            reservation.fail();
            eventRepository.save(eventFactory.createInventoryReservationFailed(orderId, "OUT_OF_STOCK", unavailable));
            return;
        }

        Map<Long, Integer> quantities = new LinkedHashMap<>();
        products.forEach((id, product) -> {
            int quantity = requested.get(id).intValue();
            product.setStockQuantity(product.getStockQuantity() - quantity);
            quantities.put(id, quantity);
        });
        reservation.reserve(quantities);
        var reservedItems = quantities.entrySet().stream()
                .map(item -> new ReservedItem(item.getKey(), item.getValue()))
                .toList();
        eventRepository.save(eventFactory.createInventoryReserved(orderId, reservation.getReservationId(), reservedItems));
    }

    @Transactional
    public void releaseInventory(UUID orderId) {
        InventoryReservation reservation = lockReservation(orderId);
        if (reservation.getStatus() == InventoryReservation.Status.RESERVED) {
            new TreeMap<>(reservation.getQuantities()).forEach((id, quantity) -> {
                Product product = repository.findForUpdate(id).orElseThrow(() -> new ProductNotFoundException(id));
                product.setStockQuantity(Math.addExact(product.getStockQuantity(), quantity));
            });
            eventRepository.save(eventFactory.createInventoryReleased(orderId, reservation.getReservationId()));
        }
        reservation.cancel();
    }

    private InventoryReservation lockReservation(UUID orderId) {
        Objects.requireNonNull(orderId, "orderId");
        reservationRepository.createIfAbsent(orderId);
        return reservationRepository.findForUpdate(orderId).orElseThrow();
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

        Product savedProduct = repository.save(product);
        productsCreated.increment();
        return savedProduct;
    }

    // --------------------
    // UPDATE
    // --------------------

    @Transactional
    public Product updateProduct(Long id, Product updatedProduct) {
        return updateProductFromCurrent(id, current -> updatedProduct);
    }

    @Transactional
    Product updateProductFromCurrent(Long id, UnaryOperator<Product> update) {
        repository.lockProduct(id);
        Product existingProduct = getProductById(id);
        Product updatedProduct = update.apply(existingProduct);

        // Validate the new data first
        validateProduct(updatedProduct);
        if (reservationRepository.reservedQuantity(id) + updatedProduct.getStockQuantity() > Integer.MAX_VALUE) {
            throw new ProductValidationException("Available and reserved stock exceed the maximum stock quantity");
        }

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

    @Transactional
    public void deleteProduct(Long id) {

        repository.lockProduct(id);
        if (!repository.existsById(id)) {
            throw new ProductNotFoundException(id);
        }
        if (reservationRepository.reservedQuantity(id) > 0) {
            throw new ProductValidationException("Cannot delete a product with active reservations");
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
