package com.fantastic.inventory;

import com.fantastic.inventory.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductRepository extends JpaRepository<Product, Long> {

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
