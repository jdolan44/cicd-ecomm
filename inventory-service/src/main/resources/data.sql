INSERT INTO product
(name, category, description, unit_price, stock_quantity, discontinued)
SELECT *
FROM (VALUES
          ('Wireless Headphones', 'ELECTRONICS',
           'Bluetooth wireless headphones.', 79.99, 25, false),
          ('USB-C Charger', 'ELECTRONICS',
           'Fast charging USB-C charger.', 29.99, 50, false),
          ('Classic T-Shirt', 'CLOTHING',
           'Cotton T-shirt.', 19.99, 100, false)
     ) AS seed(name, category, description, unit_price, stock_quantity, discontinued)
WHERE NOT EXISTS (SELECT 1 FROM product);