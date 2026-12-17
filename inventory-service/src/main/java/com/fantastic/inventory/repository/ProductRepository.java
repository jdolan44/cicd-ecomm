package com.fantastic.inventory.repository;

import com.fantastic.inventory.entity.Product;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id = :id")
    Optional<Product> findForUpdate(Long id);

    @Query(value = "SELECT id FROM product WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<Long> lockProduct(Long id);

    // Find all products in a category, ignoring capitalization
    @Query("SELECT p FROM Product p WHERE LOWER(p.category) = LOWER(:category)")
    List<Product> findByCategoryIgnoreCase(String category);

    // Optional filtering for GET /api/v1/products
    // Allows filtering by category and/or discontinued status.
    @Query("""
            SELECT p FROM Product p
            WHERE (:category IS NULL OR LOWER(p.category) = LOWER(:category))
            AND (:discontinued IS NULL OR p.discontinued = :discontinued)
            """)
    List<Product> filterProducts(String category, Boolean discontinued);
}
